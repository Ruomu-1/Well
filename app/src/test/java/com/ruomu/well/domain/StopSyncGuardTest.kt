package com.ruomu.well.domain

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 两条**「修好了但很容易被改回去」**的源码级守护。
 *
 * 为什么用这种「读源码文本做断言」的土办法：这个工程只依赖 JUnit，没有 Robolectric，
 * `WellViewModel` 是 `AndroidViewModel`（要 `Application`，还要 Compose 的 `mutableStateOf`），
 * 单测里 new 不出来；`PartnersScreen` 更是 Composable，连渲染都要 Robolectric + Compose 测试框架。
 * 而这两处要守的恰好都是**一行代码的有无**，行为测试根本没有落脚点。
 * 写法完全照 [ServerUrlGuardTest]、[PollQuietGuardTest] 的先例。
 *
 * 守的两条：
 *
 * 1. `stopSync()` 必须有 `hasServer` 守卫，而且要在补推之前。理由：`stopSync` 是唯一一个
 *    「退到后台还会主动发一次请求」的地方（`viewModelScope` 里那一发不受 `cancel` 影响，
 *    正是要它照常推完）。少了守卫，单机模式（没填服务器地址）下只要 `hasIdentity` 为真
 *    ——「以前登录过、后来把地址清空」的用户正是这样——每次切后台都会发一次注定失败的请求，
 *    把 `syncState` 刷成 `ERROR`、`syncMessage` 写成「还没填地址」。这个假错误以前界面上看不见
 *    （消息页先判 `hasServer`）；消息页一旦显示 `syncMessage`，它就变成一条红字误导用户。
 *
 * 2. `PartnersScreen` 里必须**真的读** `vm.syncMessage`。理由：`syncMessage` 在 ViewModel 里有
 *    六处写入，而 `ui/` 层曾经零引用 —— 用户把服务器填成 `http://` 域名，面板保存成功、
 *    请求一个都不发（`Net.post` 对「http + 域名」直接拒绝），屏幕上却只有一句红的
 *    「未连接服务器」，真正的原因（「请把服务器地址改成 https://…」）整个丢掉了。
 *    这条断言的价值在于：谁把这个 Text 删掉，代码里就只剩注释提到 `vm.syncMessage`，
 *    而断言前已经剥掉注释 —— 会立刻红，不会假绿。
 *
 * 读不到源码、或截出来的函数体不对劲，**一律 fail**，绝不静默通过：
 * 「截到空字符串 → 里面没有要禁的东西 → 绿」正是这类守护最坏的结果。
 */
class StopSyncGuardTest {

    /** 相对 `app/` 的路径（AGP 跑单测时的工作目录就是 `app/`）。 */
    private val viewModelPath = "src/main/java/com/ruomu/well/domain/WellViewModel.kt"
    private val partnersPath = "src/main/java/com/ruomu/well/ui/screen/PartnersScreen.kt"

    // ---------------------------------------------------------------- 读源码

    /** 两套候选路径：工作目录是 app/（AGP 默认）或工程根（某些 IDE 运行配置）。 */
    private fun readSource(relPath: String): String {
        val candidates = listOf(File(relPath), File("../app/$relPath"))
        for (f in candidates) {
            if (f.isFile) return f.readText()
        }
        fail(
            "找不到 $relPath（试过：${candidates.joinToString { it.absolutePath }}）。" +
                "守护测试读不到源码就是失效，拒绝静默通过。",
        )
        throw IllegalStateException("unreachable")
    }

    /**
     * 去掉注释后的「真代码」：块注释（KDoc）和行注释都要去掉。
     *
     * **必须去掉**：这两条断言查的是「代码里有没有读某个属性」，而这两处的注释里恰好
     * 都提到了 `vm.syncMessage`、`hasServer`、`syncMessage`（都是「为什么这么改」的说明）。
     * 不剥注释的话，代码被删掉、注释还留着，断言照样绿。
     */
    private fun codeOnly(text: String): String =
        text.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .lineSequence()
            .joinToString("\n") { it.substringBefore("//") }

    /**
     * 截出 `stopSync` 的整段文本，到下一个**成员**声明之前。
     *
     * `stopSync` 后面紧跟的是 `syncNow` 的 KDoc，所以终止点要含「空行 + 注释起始」
     * （和 [ServerUrlGuardTest.bodyOf] 的终止点列表同源）。`minLen` 给 100：函数确实短，
     * 但比这更短就说明截取逻辑坏了——截到半句话再断言「顺序对」同样是假绿。
     */
    private fun stopSyncBody(): String {
        val marker = "fun stopSync"
        val source = readSource(viewModelPath)
        val start = source.indexOf(marker)
        if (start < 0) fail("源码里找不到「$marker」：函数被改名或挪走了，守护测试失效。")
        var end = source.length
        for (next in listOf("\n    private suspend fun ", "\n    private fun ", "\n    fun ", "\n    /**")) {
            val i = source.indexOf(next, start + marker.length)
            if (i in 0 until end) end = i
        }
        val body = codeOnly(source.substring(start, end))
        if (body.length <= 100) {
            fail("截出来的「$marker」只有 ${body.length} 字符（应 > 100）：截取逻辑坏了，守护测试失效。")
        }
        return body
    }

    // ---------------------------------------------------------------- 红线

    /**
     * 一个测试方法里放四条断言（都指向同一件事：这两处修复不许被改回去）。
     *
     * 1. `syncJob?.cancel()` 还在 —— **截取边界的自检**，证明截到的确实是 `stopSync`
     *    而不是别的同名片段；截错函数时后面三条都会失去意义。
     * 2. `hasServer` 出现在 `stopSync` 里 —— 守卫没被删。
     * 3. `hasServer` 在 `pushOnce(` **之前** —— 守卫必须在补推之前，
     *    放到后面等于「先发一次注定失败的请求，再判断该不该发」，假错误一样会写进 `syncMessage`。
     * 4. `PartnersScreen` 的**真代码**里出现 `vm.syncMessage` —— 失败原因真的被显示出来了。
     */
    @Test
    fun 单机模式不许补推且失败原因必须显示() {
        // ---- ① stopSync 的 hasServer 守卫
        val body = stopSyncBody()
        assertTrue(
            "截取到的不是 stopSync：里面找不到 syncJob?.cancel()",
            body.indexOf("syncJob?.cancel()") > 0,
        )
        val guard = body.indexOf("hasServer")
        assertTrue(
            "stopSync 里必须检查 hasServer：单机模式（没填服务器地址）退到后台不许发请求，" +
                "否则必然失败并把 syncState 刷成 ERROR、syncMessage 写进一条假错误",
            guard > 0,
        )
        val push = body.indexOf("pushOnce(")
        assertTrue("stopSync 里必须补推一次（找不到 pushOnce( ) —— 函数被改写了？", push > 0)
        assertTrue(
            "hasServer 守卫必须在 pushOnce 之前：放到后面等于先发一次注定失败的请求再判断该不该发，" +
                "假错误一样会写进 syncMessage",
            guard < push,
        )

        // ---- ② 消息页真的显示 syncMessage
        val partners = codeOnly(readSource(partnersPath))
        assertTrue(
            "PartnersScreen 里必须读 vm.syncMessage：不显示的话，填了 http:// 域名的用户" +
                "永远只看到「未连接服务器」，Net 给出的真原因（改成 https://…）被丢掉",
            partners.contains("vm.syncMessage"),
        )
    }
}
