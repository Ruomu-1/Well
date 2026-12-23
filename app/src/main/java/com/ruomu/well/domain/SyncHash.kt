package com.ruomu.well.domain

import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.PointMiss
import com.ruomu.well.data.Task
import kotlin.math.floor

/**
 * 增量同步用的指纹。
 *
 * 每次同步都整份上传任务 / 打卡 / 扣分太浪费（数据线没事，但服务器要整份重写 JSON）。
 * 本地算出 8 位十六进制的指纹，和「服务器已收下的指纹」一样就只报指纹、
 * 不带数组；不一样才整套传。服务器对不上会回 needFull，App 再整套传一次。
 *
 * 用 FNV-1a **64 位**（从 32 位升上来）：
 * - 纯整数运算，JVM 上稳定，安卓和服务器不需要同一实现（只有 App 算）；
 * - 不需要加密强度，只要「改一个字就变」；
 * - 16 位十六进制。32 位只有约 43 亿种取值，改完恰好撞上旧指纹（约 1/2³²）时
 *   这一次变更就不上传、也不报错；64 位把这个概率压到可以忽略。
 *
 * **口径必须严格**：同一个任务在两次同步之间算出来的结果要一样，
 * 所以字段顺序写死、可空字段用固定占位符、数字用统一的写法（2.0 写成 2）。
 */
object SyncHash {

    fun ofTasks(list: List<Task>): String = digest(
        list.map { t ->
            listOf(
                t.id,
                t.title,
                t.kind.name,
                t.color,
                t.weekdays.joinToString(","),
                t.deadline ?: "-",
                t.dueDate ?: "-",
                if (t.archived) "1" else "0",
                // 结束时间：删除 / 改名让任务结束时必须触发一次整套上传
                t.endedAt ?: "-",
                t.createdAt,
                // 按天挂的图片也算进指纹：给任务某天加 / 删图必须触发一次整套上传。
                // 日期升序 + 固定分隔符：同一天同一组编号不管 map 底层顺序怎么变，结果都一样。
                t.dayImages.toSortedMap().entries.joinToString(";") { (day, ids) ->
                    "$day:${ids.joinToString(",")}"
                },
            ).joinToString("|")
        },
    )

    fun ofCheckIns(list: List<CheckIn>): String = digest(
        list.map { c ->
            listOf(
                c.id,
                c.taskId,
                c.date,
                c.at,
                if (c.makeup) "1" else "0",
                c.points?.let { num(it) } ?: "-",
            ).joinToString("|")
        },
    )

    fun ofMisses(list: List<PointMiss>): String = digest(
        list.map { m ->
            listOf(m.id, m.taskId, m.date, num(m.points), m.at).joinToString("|")
        },
    )

    /**
     * 条目顺序不影响结果：先排序再拼。
     * 这样「合并时把新记录插到前面」不会让指纹无意义地变一遍、白传一次全量。
     */
    fun digest(lines: List<String>): String = fnv1a(lines.sorted().joinToString("\n"))

    /** FNV-1a 64 位，返回 16 位小写十六进制。空串也有值，不会和「没算过」混起来。 */
    fun fnv1a(text: String): String {
        var h = -3750763034362895579L // 0xCBF29CE484222325
        for (b in text.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xFF)
            h *= 1099511628211L // 0x100000001B3
        }
        return java.lang.Long.toUnsignedString(h, 16).padStart(16, '0')
    }

    /**
     * 服务器上的手机号和本机是不是同一个，**要不要重传**。
     *
     * 三种输入对应三种结论，缺一不可：
     * - [hasPhone] 为 null：服务器没回这个字段 → 不知道，**不重传**。
     *   当成「没有」的话，只要本机绑了手机号，每轮同步都会把手机号明文再发一次。
     * - [hasPhone] 为 false：服务器上确实没有 → 重传。
     * - [hasPhone] 为 true：比对指纹。服务器回的是指纹不是明文，
     *   本机用同一算法自己算一遍，对不上才重传。
     *
     * 本机没绑手机号时永远不重传（`sentPhone` 与本机一致，本来就不带这个字段）。
     */
    fun phoneLost(hasPhone: Boolean?, serverHash: String, localPhone: String): Boolean {
        if (localPhone.isBlank()) return false
        if (hasPhone == null) return false
        if (!hasPhone) return true
        // 服务器说有手机号却没给指纹：信息不全，宁可不动（下一轮再对）
        if (serverHash.isBlank()) return false
        return fnv1a("phone:$localPhone") != serverHash
    }

    private fun num(v: Double): String =
        if (v == floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
}
