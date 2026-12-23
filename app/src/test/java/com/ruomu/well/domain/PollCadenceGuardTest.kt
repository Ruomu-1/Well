package com.ruomu.well.domain

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 轮询节奏与退出补传的源码级守护。
 *
 * 为什么又是读源码（同 [SheetKeyboardGuardTest] / [PollQuietGuardTest]）：
 * 这几条改的都是**协程/生命周期里的编排**——3 秒循环只在哪两页起、切页时拉几次、
 * 退出账号前先补传再清身份——单测里 new 不出 `WellViewModel`（要 Application 和 Compose 状态），
 * 真机上也看不见「停在哪页时没发请求」。所以把「代码形状」钉住，谁改回去立刻红。
 *
 * 读不到源码一律 fail，不许静默通过。
 */
class PollCadenceGuardTest {

    private fun read(rel: String): String {
        val candidates = listOf(File(rel), File("../app/$rel"))
        for (f in candidates) if (f.isFile) return f.readText()
        fail("找不到 $rel（试过：${candidates.joinToString { it.absolutePath }}）。守护测试读不到源码就是失效。")
        throw IllegalStateException("unreachable")
    }

    /** 去掉块注释和行注释后的真代码（注释里会提到被禁/被要求的写法）。 */
    private fun codeOnly(src: String): String =
        src.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .lineSequence()
            .joinToString("\n") { it.substringBefore("//") }

    /** 截出某个成员函数的文本，到下一个成员声明之前；截得太短说明截取逻辑坏了。 */
    private fun bodyOf(code: String, marker: String): String {
        val start = code.indexOf(marker)
        if (start < 0) fail("源码里找不到「$marker」：函数被改名或挪走了，守护测试失效。")
        var end = code.length
        for (next in listOf("\n    private suspend fun ", "\n    private fun ", "\n    fun ", "\n    /**")) {
            val i = code.indexOf(next, start + marker.length)
            if (i in 0 until end) end = i
        }
        val body = code.substring(start, end)
        if (body.length < 80) fail("截出来的「$marker」只有 ${body.length} 字符：截取逻辑坏了。")
        return body
    }

    private val vmPath = "src/main/java/com/ruomu/well/domain/WellViewModel.kt"
    private val appPath = "src/main/java/com/ruomu/well/ui/WellApp.kt"
    private val chatPath = "src/main/java/com/ruomu/well/ui/screen/ChatScreen.kt"

    // ---------------------------------------------------------------- 3 秒

    @Test
    fun 轮询间隔必须是三秒() {
        val vm = codeOnly(read(vmPath))
        assertTrue(
            "POLL_INTERVAL_MS 必须从 5_000 改成 3_000（用户要求：聊天相关页面 3 秒刷新一次）",
            vm.contains("private const val POLL_INTERVAL_MS = 3_000L"),
        )
        val poll = bodyOf(vm, "fun startPoll()")
        assertTrue("startPoll 必须按 POLL_INTERVAL_MS 决定间隔", poll.contains("POLL_INTERVAL_MS"))
        assertTrue("退避阈值 POLL_BACKOFF_AFTER 不许丢", poll.contains("POLL_BACKOFF_AFTER"))
        assertTrue("循环首拉要与其他 poll 去重（POLL_MIN_GAP_MS）", poll.contains("POLL_MIN_GAP_MS"))
        assertTrue(
            "每轮 poll 结束要记 lastPollAtMs：单次轻拉和循环靠它去重",
            poll.contains("lastPollAtMs = SystemClock.elapsedRealtime()"),
        )
    }

    // ---------------------------------------------------------------- 只有消息页/聊天页轮询

    @Test
    fun 轮询循环只在消息页或聊天页跑_其他页面只拉一次() {
        val app = codeOnly(read(appPath))
        assertTrue(
            "必须由界面按「前台 + 消息页或聊天页」决定轮询是否跑（pollActive）",
            app.contains("val pollActive = foreground && vm.hasIdentity && vm.hasServer &&") ||
                app.contains("val pollActive = "),
        )
        assertTrue(
            "pollActive 为真才 startPoll，否则 stopPoll",
            app.contains("if (pollActive) vm.startPoll() else vm.stopPoll()"),
        )
        assertEquals(
            "vm.startPoll() 在 WellApp 里只许出现一次（在 pollActive 那个效应里）；" +
                "ON_START 直接起循环就会回到「停在今日页也一直刷」",
            1,
            Regex("vm\\.startPoll\\(\\)").findAll(app).count(),
        )
        assertTrue(
            "切 tab 时：消息页完整同步，其他页面必须轻拉一次 pollNow",
            app.contains("if (tab == Tab.Partners) vm.syncNowIfStale() else vm.pollNow()"),
        )
        assertTrue(
            "打开应用 / 回前台时要单次轻拉（ON_START 里的 pollNow）",
            app.contains("vm.pollNow()"),
        )
        assertTrue(
            "ON_STOP 里先停 poll 再 stopSync（退到后台补推一次靠它）",
            app.indexOf("vm.stopPoll()") in 0 until app.indexOf("vm.stopSync()"),
        )
        // 暂停/resume 后如果停在轮询页，foreground 变 true 要能重新起循环
        assertTrue("foreground 要在 ON_START 置真、ON_STOP 置假", app.contains("foreground = true") && app.contains("foreground = false"))
    }

    // ---------------------------------------------------------------- 聊天页右上角三态

    @Test
    fun 聊天页右上角必须显示连接状态三态() {
        val chat = codeOnly(read(chatPath))
        assertTrue("缺「未配置服务器」", chat.contains("\"未配置服务器\""))
        assertTrue("缺「已连接服务器」", chat.contains("\"已连接服务器\""))
        assertTrue("缺「未连接服务器」", chat.contains("\"未连接服务器\""))
        assertTrue(
            "聊天页的绿灯同样要看 vm.pollOffline：否则服务器停了这页一直显示已连接",
            chat.contains("vm.pollOffline"),
        )
        assertTrue("单机（没填地址）要分出来显示「未配置服务器」", chat.contains("vm.hasServer"))
        assertTrue("长按状态字立刻重连，和消息页一致", chat.contains("vm.syncNow()"))
        assertTrue("进聊天页先轻拉一次", chat.contains("LaunchedEffect(partner.id) { vm.pollNow() }"))
    }

    // ---------------------------------------------------------------- 退出前补传

    @Test
    fun 退出账号前必须先补传允许上传的数据() {
        val vm = codeOnly(read(vmPath))
        val logout = bodyOf(vm, "fun logout()")
        assertTrue(
            "logout 必须走 afterFinalUpload：退出前把允许上传的数据补传一次",
            logout.contains("afterFinalUpload"),
        )
        assertTrue("logout 真正清身份走 clearCurrentAccount", logout.contains("clearCurrentAccount()"))

        val final = bodyOf(vm, "private fun afterFinalUpload(")
        assertTrue("单机模式（没填地址）不传", final.contains("hasServer"))
        assertTrue("没有身份不传", final.contains("hasIdentity"))
        assertTrue("被顶下线后 token 已空：没通行证不传", final.contains("data.token.isBlank()"))
        assertTrue("补传走 sync 正常那一份 pushOnce", final.contains("pushOnce()"))
        assertTrue(
            "补传必须限时（FINAL_UPLOAD_TIMEOUT_MS），没网也要能退出去",
            final.contains("withTimeoutOrNull(FINAL_UPLOAD_TIMEOUT_MS)"),
        )
        assertTrue(
            "不可传时（单机 / 无身份 / 无通行证）要先 proceed() 直接收尾，不能进网络",
            final.indexOf("proceed()") in 0 until final.indexOf("pushOnce()"),
        )

        val forget = bodyOf(vm, "fun forgetAccount(")
        assertTrue("移除当前账号同样先补传再清", forget.contains("afterFinalUpload"))
        assertTrue("移除别的账号不联网", forget.contains("id == currentId"))
    }
}
