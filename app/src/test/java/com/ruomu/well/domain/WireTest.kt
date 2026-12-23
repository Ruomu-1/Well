package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.FIELD_CHECK_INS
import com.ruomu.well.data.PointMiss
import com.ruomu.well.data.Profile
import com.ruomu.well.data.Task
import com.ruomu.well.data.SyncHashes
import com.ruomu.well.data.TaskKind
import com.ruomu.well.data.Wire
import org.junit.Assert.fail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 与服务器的字段映射。三处命名不一致（kind 大小写、misses→points、settleTime→settle），
 * 写错了服务器不会报错、只会悄悄存错，所以用「拼出来的 JSON 文本里到底有没有这段」来断言。
 */
class WireTest {

    private fun data(
        tasks: List<Task> = emptyList(),
        checkIns: List<CheckIn> = emptyList(),
        misses: List<PointMiss> = emptyList(),
    ) = AppData(
        profile = Profile("我", "23:00", false, id = "u1", code = "K7M2QP4X", phone = "13800001111"),
        tasks = tasks,
        checkIns = checkIns,
        misses = misses,
        pointsSince = "2026-11-25",
        token = "tok-1",
        serverSince = "2026-12-03T01:00:00.000Z",
    )

    private fun hashesOf(d: AppData) = SyncHashes(
        tasks = SyncHash.ofTasks(d.tasks),
        checkIns = SyncHash.ofCheckIns(d.checkIns),
        points = SyncHash.ofMisses(d.misses),
    )

    @Test
    fun 任务种类要转成服务器认识的小写() {
        assertEquals("daily", Wire.wireKind(TaskKind.DAILY))
        assertEquals("todo", Wire.wireKind(TaskKind.TODO))
        assertEquals(TaskKind.TODO, Wire.kindOf("todo"))
        assertEquals(TaskKind.DAILY, Wire.kindOf("daily"))
        // 认不出来时按每日任务处理，至少不会让任务消失
        assertEquals(TaskKind.DAILY, Wire.kindOf(null))
        assertEquals(TaskKind.DAILY, Wire.kindOf("TODO"))
    }

    @Test
    fun 一次性待办发出去是小写todo_到期日跟着走() {
        val json = Wire.task(todoTask(id = "t9", dueDate = "2026-12-08"))
        assertTrue(json, json.contains("\"kind\":\"todo\""))
        assertTrue(json, json.contains("\"dueDate\":\"2026-12-08\""))
        assertTrue(json, json.contains("\"deadline\":null"))
    }

    @Test
    fun 每日任务发出去是小写daily_星期和截止时间都在() {
        val json = Wire.task(dailyTask(id = "d9", weekdays = listOf(1, 3, 5), deadline = "21:30"))
        assertTrue(json, json.contains("\"kind\":\"daily\""))
        assertTrue(json, json.contains("\"weekdays\":[1,3,5]"))
        assertTrue(json, json.contains("\"deadline\":\"21:30\""))
        assertTrue(json, json.contains("\"dueDate\":null"))
    }

    @Test
    fun 结束时间跟着任务走_没有时发null() {
        val ended = Wire.task(dailyTask(id = "d9", archived = true, endedAt = isoAt("2026-12-02", "10:00")))
        assertTrue(ended, ended.contains("\"endedAt\":\"2026-12-02T10:00:00.000+08:00\""))
        assertTrue(ended, ended.contains("\"archived\":true"))
        val open = Wire.task(dailyTask(id = "d9"))
        assertTrue(open, open.contains("\"endedAt\":null"))
        assertTrue(open, open.contains("\"archived\":false"))
    }

    @Test
    fun 扣分记录发出去字段名是points() {
        val json = Wire.miss(miss("m1", "d1", "2026-12-02", 2.0))
        assertTrue(json, json.contains("\"points\":2"))
        assertTrue(json, json.contains("\"date\":\"2026-12-02\""))
    }

    @Test
    fun 整份同步载荷_三块数组都在_身份字段齐全() {
        val d = data(
            tasks = listOf(dailyTask(id = "d1")),
            checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-03")),
            misses = listOf(miss("m1", "d1", "2026-12-02")),
        )
        val json = Wire.syncBody(
            data = d,
            settle = "23:00",
            todayPoints = 4.0,
            totalPoints = -1.0,
            today = "2026-12-03",
            nowHm = "09:30",
            tzMinutes = 480,
            hashes = hashesOf(d),
        )
        assertTrue(json, json.contains("\"today\":\"2026-12-03\""))
        assertTrue(json, json.contains("\"now\":\"09:30\""))
        assertTrue(json, json.contains("\"tz\":480"))
        assertTrue(json, json.contains("\"token\":\"tok-1\""))
        assertTrue(json, json.contains("\"since\":\"2026-12-03T01:00:00.000Z\""))
        assertTrue(json, json.contains("\"id\":\"u1\""))
        assertTrue(json, json.contains("\"code\":\"K7M2QP4X\""))
        // 密码散列没变（空 -> 空）就不上行：这是的口径，见下一个用例
        assertFalse(json, json.contains("\"pw\""))
        assertTrue(json, json.contains("\"settle\":\"23:00\""))
        assertTrue(json, json.contains("\"points\":{\"today\":4,\"total\":-1}"))
        assertTrue(json, json.contains("\"pointsSince\":\"2026-11-25\""))
        assertTrue(json, json.contains("\"tasks\":[{"))
        assertTrue(json, json.contains("\"checkIns\":[{"))
    }

    @Test
    fun 手机号和密码散列只在变了的时候才上行() {
        // 每 5 秒重发一次手机号和可离线爆破的散列，等于把暴露面放大上千倍。
        // 口径：没变就不带这个键；带空串是「我就是要清掉」，两者不能混。
        val d = data().copy(sentPhone = "13800001111", sentPw = "")
        fun body(x: AppData) = Wire.syncBody(
            data = x, settle = "23:00", todayPoints = 0.0, totalPoints = 0.0,
            today = "2026-12-03", nowHm = "09:30", tzMinutes = 480, hashes = hashesOf(x),
        )
        val same = body(d)
        assertFalse(same, same.contains("\"phone\""))
        assertFalse(same, same.contains("\"pw\""))

        val changed = d.copy(profile = d.profile?.copy(phone = "13900002222", password = "v2.100000.a.b"))
        val after = body(changed)
        assertTrue(after, after.contains("\"phone\":\"13900002222\""))
        assertTrue(after, after.contains("\"pw\":\"v2.100000.a.b\""))

        // 解绑手机号：变了（有值 -> 空），必须照常带出去，否则服务器上还留着旧号
        val unbound = d.copy(profile = d.profile?.copy(phone = ""))
        val unboundJson = body(unbound)
        assertTrue(unboundJson, unboundJson.contains("\"phone\":\"\""))
    }

    @Test
    fun 同步载荷带上伙伴许可() {
        // 必须带：不带的话服务器会按「全局关」处理，用户以为开了其实没开
        val d = data()
        val json = Wire.syncBody(d, "23:00", 0.0, 0.0, "2026-12-03", "09:30", 480, hashes = hashesOf(d))
        assertTrue(json, json.contains("\"share\":{\"global\":false,\"points\":false,\"partners\":{}}"))
    }

    @Test
    fun 积分关着时不给伙伴看积分() {
        // share.points 要看「积分计算」的开关，不能只信存盘那个值。
        // 新手机刚登录时 pointsEnabled 是默认的 false、share.points 读出来是 true，
        // 只信后者的话，服务器会把积分继续发给伙伴。
        val off = data().copy(pointsEnabled = false, share = com.ruomu.well.data.PartnerShare(global = true, points = true))
        assertTrue(Wire.me(off, "23:00", 0.0, 0.0), Wire.me(off, "23:00", 0.0, 0.0).contains("\"points\":false,\"partners\""))

        val on = data().copy(pointsEnabled = true, share = com.ruomu.well.data.PartnerShare(global = true, points = true))
        assertTrue(Wire.me(on, "23:00", 0.0, 0.0), Wire.me(on, "23:00", 0.0, 0.0).contains("\"points\":true,\"partners\""))
    }

    @Test
    fun 单独许可的键就是身份编号_不能再包引号() {
        // 服务器按 viewers[partnerId] 查；键写成 "\"p1\"" 就永远查不到，等于没开
        val withShare = data().copy(
            share = com.ruomu.well.data.PartnerShare(global = false, partners = mapOf("p1" to true)),
        )
        val json = Wire.syncBody(withShare, "23:00", 0.0, 0.0, "2026-12-03", "09:30", 480, hashes = hashesOf(withShare))
        assertTrue(json, json.contains("\"partners\":{\"p1\":true}"))
        assertFalse(json, json.contains("\\\"p1\\\""))
    }

    @Test
    fun 登录载荷_身份码这条路() {
        val json = Wire.loginBody(code = "K7M2QP4X", phone = "", password = "demo-pass-1", pwHash = "v2.1.a.b")
        assertTrue(json, json.contains("\"code\":\"K7M2QP4X\""))
        assertFalse(json, json.contains("\"phone\""))
        assertTrue(json, json.contains("\"password\":\"demo-pass-1\""))
        assertTrue(json, json.contains("\"pw\":\"v2.1.a.b\""))
    }

    @Test
    fun 登录载荷_手机号这条路() {
        val json = Wire.loginBody(code = "", phone = "13800001111", password = "demo-pass-1", pwHash = "v2.1.a.b")
        assertTrue(json, json.contains("\"phone\":\"13800001111\""))
        assertFalse(json, json.contains("\"code\""))
    }

    @Test
    fun 字符串里的引号和换行要转义_不能拼出坏JSON() {
        val t = dailyTask(id = "d1").copy(title = "他说\"要练\"\n然后\\跑")
        val json = Wire.task(t)
        assertTrue(json, json.contains("他说\\\"要练\\\"\\n然后\\\\跑"))
        // 原来这里数「引号个数是不是偶数」——`{"id":"d1"` 这种缺右括号的也能通过。
        // 改成真的扫一遍结构：括号配平、引号成对、字符串里没有裸控制字符。
        assertJsonShape(json)
    }

    @Test
    fun 每种载荷的结构都是完整的_括号配平引号成对() {
        val d = data(tasks = listOf(dailyTask()), checkIns = listOf(checkIn()), misses = listOf(miss("m1", "d1", "2026-12-02")))
        assertJsonShape(Wire.syncBody(d, "23:00", 4.0, -1.0, "2026-12-03", "09:30", 480, hashes = hashesOf(d)))
        assertJsonShape(Wire.me(d, "23:00", 4.0, -1.0))
        assertJsonShape(Wire.task(dailyTask()))
        assertJsonShape(Wire.checkIn(checkIn()))
        assertJsonShape(Wire.miss(miss("m1", "d1", "2026-12-02")))
        assertJsonShape(Wire.loginBody("K7M2QP4X", "", "demo-pass-1", "v2.1.a.b"))
        assertJsonShape(Wire.chatBody(d, "p1", "在吗", "c1"))
        assertJsonShape(Wire.deleteAccountBody(d, "demo-pass-1"))
    }

    @Test
    fun 没有身份时载荷也合法_空字符串而不是null() {
        val json = Wire.me(AppData(profile = null), "23:00", 0.0, 0.0)
        assertTrue(json, json.contains("\"id\":\"\""))
        assertTrue(json, json.contains("\"nickname\":\"我\""))
        // 身份码也只在变化时才带：全新安装（sentCode 和 code 都是空）时不上行，
        // 服务器那边「没带 = 沿用原值」，行为不变（见下一个用例）。
        assertFalse(json, json.contains("\"code\""))
    }

    @Test
    fun 身份码也只在变了的时候才上行() {
        // 身份码是「恢复身份」凭据的一半，和密码散列一个级别：局域网 http 下每 5 秒重发一次
        // 等于每 5 秒多送半把钥匙。
        //
        // 前提是**对面确认是较新的服务端**（apiVersion >= 2）：老服务端没有
        // 「没带就沿用」这条兜底，会直接判「身份码格式不对」。
        // 所以这里显式把版本给成 2，才是在测「新服务端之下的省略」。
        val d = data().copy(sentCode = "K7M2QP4X", serverApiVersion = 2)
        fun body(x: AppData) = Wire.me(x, "23:00", 0.0, 0.0)
        val same = body(d)
        assertFalse(same, same.contains("\"code\""))

        // 服务器那份回滚 / 重装之后要能补传：清成空串（sentCode = ""）就会重新带上
        val resend = body(d.copy(sentCode = ""))
        assertTrue(resend, resend.contains("\"code\":\"K7M2QP4X\""))

        // 身份码换过一次（理论上不会，但别让它改不出来）
        val changed = body(d.copy(profile = d.profile?.copy(code = "PPPP5555")))
        assertTrue(changed, changed.contains("\"code\":\"PPPP5555\""))
    }

    @Test
    fun 头像表情跟着同步走_不再写死空串() {
        // 这里一直发 ""，服务器存了个空；用户选的 emoji 要真的送到
        val d = data().copy(profile = Profile("我", "23:00", false, id = "u1", avatarEmoji = "🐱"))
        val json = Wire.me(d, "23:00", 0.0, 0.0)
        assertTrue(json, json.contains("\"avatarEmoji\":\"🐱\""))
    }

    @Test
    fun 增量同步_指纹对得上就不带数组() {
        val d = data(tasks = listOf(dailyTask(id = "d1")))
        val h = hashesOf(d)
        // 服务器已收下的就是这份
        val acked = d.copy(ackedTasks = h.tasks, ackedCheckIns = h.checkIns, ackedPoints = h.points)
        val json = Wire.syncBody(
            data = acked,
            settle = "23:00",
            todayPoints = 0.0,
            totalPoints = 0.0,
            today = "2026-12-03",
            nowHm = "09:30",
            tzMinutes = 480,
            hashes = h,
            includeTasks = h.tasks != acked.ackedTasks,
            includeCheckIns = h.checkIns != acked.ackedCheckIns,
            includeMisses = h.points != acked.ackedPoints,
        )
        assertFalse(json, json.contains("\"tasks\":["))
        assertFalse(json, json.contains("\"checkIns\":["))
        assertFalse(json, json.contains("\"points\":["))
        // 指纹本身一定要带：服务器靠它判断「这次要不要让你整套重传」
        assertTrue(json, json.contains("\"tasksHash\":\"${h.tasks}\""))
        assertTrue(json, json.contains("\"pointsHash\":\"${h.points}\""))
    }

    @Test
    fun 增量同步_本地改过就带数组() {
        val d = data(tasks = listOf(dailyTask(id = "d1")))
        val h = hashesOf(d)
        val json = Wire.syncBody(
            data = d,
            settle = "23:00",
            todayPoints = 0.0,
            totalPoints = 0.0,
            today = "2026-12-03",
            nowHm = "09:30",
            tzMinutes = 480,
            hashes = h,
            includeTasks = true,
            includeCheckIns = false,
            includeMisses = false,
        )
        assertTrue(json, json.contains("\"tasks\":[{"))
        assertFalse(json, json.contains("\"checkIns\":["))
    }

    @Test
    fun 反馈体带通行证_版本号与平台() {
        val json = Wire.feedbackBody(data(), "补卡第二张没反应", "0.7.0")
        assertTrue(json, json.contains("\"token\":\"tok-1\""))
        assertTrue(json, json.contains("\"text\":\"补卡第二张没反应\""))
        assertTrue(json, json.contains("\"version\":\"0.7.0\""))
        assertTrue(json, json.contains("\"platform\":\"android\""))
    }

    @Test
    fun 身份码能不能省略要看服务端版本() {
        // 身份码默认「没变就不带」，但老服务端
        // 收到不带 code 的请求会直接判「身份码格式错误」——于是老服务端上会变成
        // 「成功一次、失败一次」的交替，用户每天都会看到同步在报错。
        // 所以只有对面确认是 apiVersion >= 2，才敢省。
        val base = data()
        fun me(x: AppData) = Wire.me(x, "23:00", 0.0, 0.0)

        // 1) 不知道对面是谁（0 = 老服务端 / 还没收到过回包）：本机认为早就传过了也必须带
        val unknown = base.copy(sentCode = "K7M2QP4X", serverApiVersion = 0)
        assertTrue(me(unknown), me(unknown).contains("\"code\":\"K7M2QP4X\""))

        // 2) 新服务端 + 身份码没变：省掉（局域网 http 下每 5 秒重发一次等于多送半把钥匙）
        val modern = base.copy(sentCode = "K7M2QP4X", serverApiVersion = 2)
        assertFalse(me(modern), me(modern).contains("\"code\""))

        // 3) 新服务端但身份码变了：照常带上去，否则服务器上还是旧码
        val changed = base.copy(sentCode = "OLDOLD22", serverApiVersion = 2)
        assertTrue(me(changed), me(changed).contains("\"code\":\"K7M2QP4X\""))

        // 4) 版本是 1：同样不敢省（判据是 >= 2，不是 > 0）
        val v1 = base.copy(sentCode = "K7M2QP4X", serverApiVersion = 1)
        assertTrue(me(v1), me(v1).contains("\"code\":\"K7M2QP4X\""))
    }

    @Test
    fun 配额暂停中的那一类_数组和指纹都不带() {
        // 5 万条打卡每 5 秒重传一次就是几 MB，纯浪费；
        // 而「只带指纹、不带数组」会被服务器回 needFull，又变成整套重传。所以两样都不带。
        val d = data(
            tasks = listOf(dailyTask(id = "d1")),
            checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-03")),
        )
        val h = hashesOf(d)
        val json = Wire.syncBody(
            data = d,
            settle = "23:00",
            todayPoints = 0.0,
            totalPoints = 0.0,
            today = "2026-12-03",
            nowHm = "09:30",
            tzMinutes = 480,
            hashes = h,
            includeCheckIns = true,
            suppressed = setOf(FIELD_CHECK_INS),
        )
        assertFalse(json, json.contains("\"checkIns\":["))
        assertFalse(json, json.contains("\"checkInsHash\""))
        // 别的类照常上行：一类超限不能把同步整体拖住
        assertTrue(json, json.contains("\"tasks\":[{"))
        assertTrue(json, json.contains("\"tasksHash\":\"${h.tasks}\""))
    }

    // ---------------------------------------------------------------- /api/poll

    @Test
    fun poll请求体只带通行证和poll自己的游标() {
        val d = data().copy(
            pollSince = "2026-12-03T02:00:05.000Z",
            // serverSince 故意给一个**不同**的值：如果实现里错用了它，这条就会红
            serverSince = "2026-12-03T01:00:00.000Z",
        )
        val json = Wire.pollBody(d)
        assertJsonShape(json)
        assertTrue(json, json.contains("\"token\":\"tok-1\""))
        assertTrue(json, json.contains("\"since\":\"${d.pollSince}\""))
        // 两条通道的游标必须分开：拿 sync 的 serverTime 当 poll 的 since 会漏消息
        assertFalse(json, json.contains(d.serverSince))
        // poll 只拉内容，不该把任务 / 打卡 / 指纹带上去
        assertFalse(json, json.contains("\"me\""))
        assertFalse(json, json.contains("\"tasks\""))
        assertFalse(json, json.contains("\"tasksHash\""))
    }

    @Test
    fun 没有poll游标时since是空串_服务器按从头带处理() {
        // 第一次 poll / 老数据没有这个键：`since: ""` → 服务器 Date.parse 失败 → 从头带
        val json = Wire.pollBody(data())
        assertJsonShape(json)
        assertTrue(json, json.contains("\"since\":\"\""))
    }

    /**
     * 登记新身份：建号这一步服务器手上什么都没有，
     * 昵称 / 身份码 / 散列 / 结算与减分起点必须一次带全，否则要等下一次 sync 才补齐。
     * 明文 `password` 只在「这个身份码已经存在」时给服务器核对是不是同一人。
     */
    @Test
    fun 登记新身份带整份我是谁和明文密码() {
        val d = AppData(
            profile = Profile(
                nickname = "小测",
                id = "u9",
                code = "K7M2QP4X",
                phone = "13800001111",
                password = "v2.100000.c2FsdA.aGFzaA",
            ),
            tasks = emptyList(),
            pointsSince = "2026-12-14",
        )
        val json = Wire.registerBody(d, password = "abc123456", settle = "23:00", today = "2026-12-14", tzMinutes = 480)
        assertJsonShape(json)
        assertTrue(json, json.contains("\"password\":\"abc123456\""))
        // 第一次登记：sentCode 是空的，所以身份码一定在（新账号必须有身份码）
        assertTrue(json, json.contains("\"code\":\"K7M2QP4X\""))
        // 落库的散列也跟着走（sentPw 还是空的）
        assertTrue(json, json.contains("\"pw\":\"v2.100000.c2FsdA.aGFzaA\""))
        assertTrue(json, json.contains("\"pointsSince\":\"2026-12-14\""))
        assertTrue(json, json.contains("\"tz\":480"))
        assertTrue(json, json.contains("\"nickname\":\"小测\""))
    }

    /** 减分起点空着时要拿今天兜底，不能给服务器一个空串。 */
    @Test
    fun 登记时没有减分起点就用今天() {
        val d = AppData(profile = Profile(nickname = "x", id = "u8", code = "K7M2QP4X", password = "v2.100000.c2FsdA.aGFzaA"))
        val json = Wire.registerBody(d, password = "abc123456", settle = "23:00", today = "2026-12-14", tzMinutes = 480)
        assertJsonShape(json)
        assertTrue(json, json.contains("\"pointsSince\":\"2026-12-14\""))
    }
    @Test
    fun 删除打卡的墓碑只在有时才带() {
        val d = data(checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-03")))
        val plain = Wire.syncBody(d, "23:00", 0.0, 0.0, "2026-12-03", "09:30", 480, hashes = hashesOf(d))
        assertFalse(plain, plain.contains("deletedCheckIns"))

        val withTomb = d.copy(checkIns = emptyList(), deletedCheckIns = listOf("d1@2026-12-03"))
        val json = Wire.syncBody(withTomb, "23:00", 0.0, 0.0, "2026-12-03", "09:30", 480, hashes = hashesOf(withTomb))
        assertTrue(json, json.contains("\"deletedCheckIns\":[\"d1@2026-12-03\"]"))
        assertTrue(json, json.contains("\"checkIns\":[]"))
    }
}


/**
 * 极简 JSON 形状检查（不做真正解析：org.json 在 JVM 单测里是桩）。
 *
 * 比「引号个数是偶数」强的地方：能抓住括号不配平、引号没闭合、
 * 字符串里带了没转义的控制字符（`\u0001` 之类）这三类最常见的拼装事故。
 */
private fun assertJsonShape(json: String) {
    var depth = 0
    var inStr = false
    var esc = false
    for (c in json) {
        if (inStr) {
            if (esc) {
                esc = false
            } else when {
                c == '\\' -> esc = true
                c == '"' -> inStr = false
                c.code < 0x20 -> fail("字符串里有未转义的控制字符 U+%04X：$json".format(c.code))
            }
        } else {
            when (c) {
                '"' -> inStr = true
                '{', '[' -> depth++
                '}', ']' -> {
                    depth--
                    if (depth < 0) fail("括号不配平：$json")
                }
            }
        }
    }
    if (inStr) fail("引号没闭合：$json")
    if (depth != 0) fail("括号不配平（还差 $depth 层）：$json")
}
