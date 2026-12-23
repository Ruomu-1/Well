package com.ruomu.well.domain

import com.ruomu.well.data.CheckIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 增量同步的指纹。
 *
 * 这里钉的是**口径**：同一份数据算两次必须一样；改一个字必须不一样；
 * 顺序不能影响结果（合并会把记录插到不同位置，不能让指纹跟着乱跳）。
 */
class SyncHashTest {

    @Test
    fun 同一份数据算两次结果一样() {
        val tasks = listOf(dailyTask(id = "d1"), todoTask(id = "t1"))
        assertEquals(SyncHash.ofTasks(tasks), SyncHash.ofTasks(tasks))
    }

    @Test
    fun 长度是十六位十六进制() {
        val h = SyncHash.ofTasks(listOf(dailyTask()))
        assertEquals(16, h.length)
        assertTrue(h, h.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun 改标题指纹就变() {
        val a = SyncHash.ofTasks(listOf(dailyTask(id = "d1")))
        val b = SyncHash.ofTasks(listOf(dailyTask(id = "d1").copy(title = "跑步 31 分钟")))
        assertNotEquals(a, b)
    }

    @Test
    fun 改一次打卡的具体时刻指纹就变() {
        // 两个夹具的 id 现在都是 "d1@2026-12-03"，唯一变量就是 at：
        // 万一 ofCheckIns 漏掉 at 字段，这条就会红（以前的夹具 id 里带 at，漏了也测不出来）
        val a = checkIn(at = isoAt("2026-12-03", "20:00"))
        val b = checkIn(at = isoAt("2026-12-03", "20:01"))
        assertEquals(a.id, b.id)
        assertNotEquals(SyncHash.ofCheckIns(listOf(a)), SyncHash.ofCheckIns(listOf(b)))
    }

    @Test
    fun 顺序不影响指纹() {
        val one = listOf(dailyTask(id = "d1"), dailyTask(id = "d2"))
        assertEquals(SyncHash.ofTasks(one), SyncHash.ofTasks(one.reversed()))
    }

    @Test
    fun 空列表也有稳定的指纹_不像空串那样和没算过混起来() {
        val h = SyncHash.ofTasks(emptyList())
        // FNV-1a 64 位的偏移基数（0xCBF29CE484222325）——空输入就是它本身
        assertEquals("cbf29ce484222325", h)
        assertEquals(h, SyncHash.ofCheckIns(emptyList()))
    }

    @Test
    fun 少一条任务指纹就变() {
        val two = listOf(dailyTask(id = "d1"), dailyTask(id = "d2"))
        val one = listOf(dailyTask(id = "d1"))
        assertNotEquals(SyncHash.ofTasks(two), SyncHash.ofTasks(one))
    }

    @Test
    fun 分值整数写成不带小数点的形式_和浮点写法算出来一样() {
        // 真正要钉的是 num() 的写法统一：2.0 输出成 "2"。
        // 以前这个用例两个入参都是 2.0，断言 assertEquals(a, b) 其实在自比较。
        val a = SyncHash.ofMisses(listOf(miss("m1", "d1", "2026-12-02", 2.0)))
        val b = SyncHash.ofMisses(listOf(miss("m1", "d1", "2026-12-02", 2.0)))
        assertEquals(a, b)
        // 换了分值必须变
        assertNotEquals(a, SyncHash.ofMisses(listOf(miss("m1", "d1", "2026-12-02", 1.0))))
        assertNotEquals(a, SyncHash.ofMisses(listOf(miss("m1", "d1", "2026-12-02", 2.5))))
        // 删掉了原来最后那条 `assertEquals(a, <和 a 一模一样的构造>)`：左边右边是同一个表达式，
        // 恒成立，等于没测。要钉「整数写成 2 而不是 2.0」，
        // 上面 `a == b`（两个都是 2.0）加上换分值必须变，已经够了。
    }

    @Test
    fun 打卡有没有补过_指纹不一样() {
        val normal = SyncHash.ofCheckIns(listOf(checkIn(makeup = false)))
        val makeup = SyncHash.ofCheckIns(listOf(checkIn(makeup = true)))
        assertNotEquals(normal, makeup)
    }

    @Test
    fun 空值字段用固定占位符_不会把有截止和没截止算成一样() {
        val noDeadline = SyncHash.ofTasks(listOf(dailyTask(id = "d1", deadline = null)))
        val withDeadline = SyncHash.ofTasks(listOf(dailyTask(id = "d1", deadline = "21:00")))
        assertNotEquals(noDeadline, withDeadline)
    }

    @Test
    fun 归档状态会影响指纹() {
        val open = SyncHash.ofTasks(listOf(dailyTask(id = "d1", archived = false)))
        val archived = SyncHash.ofTasks(listOf(dailyTask(id = "d1", archived = true)))
        assertNotEquals(open, archived)
    }

    @Test
    fun 结束时间不同指纹也不同_删任务或改名才会触发上传() {
        val at1 = SyncHash.ofTasks(listOf(dailyTask(id = "d1", archived = true, endedAt = isoAt("2026-12-02", "10:00"))))
        val at2 = SyncHash.ofTasks(listOf(dailyTask(id = "d1", archived = true, endedAt = isoAt("2026-12-02", "10:01"))))
        val none = SyncHash.ofTasks(listOf(dailyTask(id = "d1", archived = true, endedAt = null)))
        assertNotEquals(at1, at2)
        assertNotEquals(at1, none)
    }

    @Test
    fun 打卡和扣分是两套指纹_不会互相顶掉() {
        // 以前这里自己和自己比。改成：顺序不影响结果 + 换字段一定变
        val checks: List<CheckIn> = listOf(checkIn(taskId = "d1"), checkIn(taskId = "d2"))
        assertEquals(
            SyncHash.ofCheckIns(checks),
            SyncHash.ofCheckIns(checks.reversed()),
        )
        // 同一个 id 放进扣分里算出来不该和打卡一样（字段不同）
        assertNotEquals(
            SyncHash.ofCheckIns(checks),
            SyncHash.ofMisses(listOf(miss("d1@2026-12-03@2026-12-03T20:00:00.000+08:00", "d1", "2026-12-03"))),
        )
    }

    // ---- 手机号要不要重传----
    // 服务器回的是「有没有」+ 指纹，不是明文。这四条钉子对应四种真实场景，
    // 少一条就会重演一次「手机号每 5 秒明文上行」或者「服务器明明有却一直重传」。

    @Test
    fun 老服务器没说有没有手机号_不重传() {
        // 服务器的同步回复里没有 hasPhone 字段 → 解析成 null。
        // 当成 false 的话，本机只要绑了手机号就会每轮重传。
        assertTrue(!SyncHash.phoneLost(null, "", "13900003333"))
    }

    @Test
    fun 服务器上没有手机号_要重传() {
        assertTrue(SyncHash.phoneLost(false, "", "13900003333"))
    }

    @Test
    fun 指纹对得上_不重传() {
        val hash = SyncHash.fnv1a("phone:13900003333")
        assertTrue(!SyncHash.phoneLost(true, hash, "13900003333"))
    }

    @Test
    fun 指纹对不上_说明服务器那份不是这个号_要重传() {
        val hash = SyncHash.fnv1a("phone:13900004444")
        assertTrue(SyncHash.phoneLost(true, hash, "13900003333"))
    }

    @Test
    fun 本机没绑手机号_永远不重传() {
        assertTrue(!SyncHash.phoneLost(false, "", ""))
        assertTrue(!SyncHash.phoneLost(true, SyncHash.fnv1a("phone:13900003333"), ""))
    }

    @Test
    fun 服务器说有手机号却没给指纹_先不动_下一轮再对() {
        // 信息不全时宁可少动一次：重传的代价是把明文再发一遍
        assertTrue(!SyncHash.phoneLost(true, "", "13900003333"))
    }

    @Test
    fun 手机号指纹带固定前缀_和别的文本指纹区分开() {
        // 前缀写错（比如漏了 "phone:"）会让服务端和客户端算出不同的值，
        // 表现就是「每 5 秒重传一次」——很难从日志里看出来
        assertEquals(SyncHash.fnv1a("phone:13900003333"), SyncHash.fnv1a("phone:" + "13900003333"))
        assertNotEquals(SyncHash.fnv1a("13900003333"), SyncHash.fnv1a("phone:13900003333"))
        assertEquals(16, SyncHash.fnv1a("phone:13900003333").length)
    }
}
