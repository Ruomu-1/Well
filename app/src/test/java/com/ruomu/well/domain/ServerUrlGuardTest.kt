package com.ruomu.well.domain

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 服务器地址两条**顺序/兜底红线**的源码级守护。
 *
 * 为什么用这种「读源码」的土办法：这个工程只依赖 JUnit，没有 Robolectric，
 * `WellViewModel` 是 `AndroidViewModel`（要 `Application`、还要 Compose 的 `mutableStateOf`），
 * 单测里根本 new 不出来，`setServerUrl` 的行为测不了。而这里要守的恰好是**顺序**：
 *
 * ```
 * val raw = url.trim()
 * if (raw.isNotBlank() && !isUsableServerUrl(raw)) return false   // ① 先按原样输入判
 * val v = customServer(raw)                                       // ② 再做存量迁移
 * commit(...)                                                     // ③ 最后才落盘
 * ```
 *
 * 谁要是把 ② 挪到 ① 前面，`customServer` 会先把等于存量兜底值的输入吞成空串，
 * 校验看到的就不是用户真填的那个地址；谁要是把 ③ 挪到 ① 前面，「填了手机自己的地址」
 * 会**先存进盘**再返回 false —— 面板弹一句错，地址却已经改成 `127.0.0.1` 了。
 *
 * ⚠️ 写这个文件的第二条铁律：**本文档注释里不许出现字面的「斜杠星号」或「星号斜杠」**。
 * Kotlin 的块注释支持嵌套，KDoc 里写一个开头的「斜杠星号」会把外层注释吞掉一半，
 * 编译直接报 `Expecting member declaration`（第一版就是这么炸的）。同理，[codeOnly]
 * 要剥注释，也是因为 KDoc 里会提到被禁的字符串。
 */
class ServerUrlGuardTest {

    /** 相对 `app/` 的路径（AGP 跑单测时的工作目录就是 `app/`）。 */
    private val viewModelPath = "src/main/java/com/ruomu/well/domain/WellViewModel.kt"
    private val modelPath = "src/main/java/com/ruomu/well/data/Model.kt"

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
     * 截出 `marker` 所在函数的整段文本，到下一个**顶层或成员**函数声明之前。
     *
     * [minLen] 按函数长短分别给：`setServerUrl` 带一屏注释，500 字符起步；
     * `serverBase` 是一行表达式函数，20 字符就够。**不要一刀切**——统一下限会让
     * 一行函数假红，或者逼着把下限压低，把长函数的截取保护也一起放松掉。
     *
     * 终止点是「下一个函数/成员的起始」：类成员（4 空格缩进）与顶层函数（列 0）都算，
     * 紧随其后的 KDoc 也提前断（「空行 + 注释起始」这个组合），免得把下一个函数的注释文本吃进来。
     * `serverBase` 后面紧跟的是 `fun hasServer` 的 KDoc，所以边界停在两者之间的空行。
     *
     * 截取自检失败必须 fail：截到空字符串再断言「里面没有什么」正是最坏的结果（假绿）。
     */
    private fun bodyOf(marker: String, relPath: String = viewModelPath, minLen: Int = 500): String {
        val source = readSource(relPath)
        val start = source.indexOf(marker)
        if (start < 0) fail("源码里找不到「$marker」：函数被改名或挪走了，守护测试失效。")
        var end = source.length
        val delimiters = listOf(
            "\n    private suspend fun ",
            "\n    private fun ",
            "\n    fun ",
            "\n    internal fun ",
            "\n    val ",
            "\n    /**",
            "\nfun ",
            "\ninternal fun ",
            "\nprivate fun ",
            "\n\n/**",
        )
        for (next in delimiters) {
            val i = source.indexOf(next, start + marker.length)
            if (i in 0 until end) end = i
        }
        val body = source.substring(start, end)
        if (body.length <= minLen) {
            fail("截出来的「$marker」只有 ${body.length} 字符（应 > $minLen）：截取逻辑坏了，守护测试失效。")
        }
        return body
    }

    /**
     * 去掉注释后的「真代码」：块注释（KDoc）和行注释都要去掉。
     *
     * **必须去掉**：这些断言查的是「代码里有没有某串」，而 KDoc 里恰好写着
     * `.ifBlank { DEFAULT_SERVER }`、`commit(`、`customServer(raw)` 这些词（都是「以前怎么错」的说明）。
     * 不去注释的话，代码被改坏了注释还让断言变绿——[PollQuietGuardTest] 第一轮变异自检就栽在这上面。
     *
     * 这个文件与 Model.kt、WellViewModel.kt 的被截函数体里都没有含注释记号的字符串字面量，
     * 所以「先按块注释整体替换、再逐行切行注释」就够，不需要真解析。
     */
    private fun codeOnly(body: String): String =
        body.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .lineSequence()
            .joinToString("\n") { it.substringBefore("//") }

    private fun setServerUrlCode(): String = codeOnly(bodyOf("fun setServerUrl"))

    // ---------------------------------------------------------------- 三条红线

    @Test
    fun 拦下本机地址时必须先返回false再落盘() {
        val code = setServerUrlCode()
        val guard = code.indexOf("!isUsableServerUrl(raw)")
        val commit = code.indexOf("commit(")
        assertTrue("setServerUrl 里必须用**原样输入**做校验（`!isUsableServerUrl(raw)`）", guard > 0)
        assertTrue("setServerUrl 里必须真的落盘（找不到 commit( )）", commit > 0)
        assertTrue(
            "校验必须发生在 commit 之前：否则「填了手机自己的地址」会先被存进盘再返回 false，" +
                "用户重开面板看到的就是那个本来该被拒的地址",
            guard < commit,
        )
    }

    @Test
    fun 校验必须在customServer之前() {
        val code = setServerUrlCode()
        val guard = code.indexOf("!isUsableServerUrl(raw)")
        val migrate = code.indexOf("customServer(raw)")
        assertTrue("守卫行没了（`!isUsableServerUrl(raw)`）：校验被删掉了", guard > 0)
        assertTrue("setServerUrl 里必须调用 customServer(raw) 做存量迁移", migrate > 0)
        assertTrue(
            "原样输入校验必须在 customServer 之前：customServer 会把等于存量兜底值的输入吞成空串，" +
                "先迁移再校验，用户手打一遍 127.0.0.1 就被当成「清空地址」静默成功了",
            guard < migrate,
        )
    }

    /**
     * `serverBase` 的函数体里**一个 `DEFAULT_SERVER` 都不许出现**。
     *
     * 为什么查「函数体里有没有这个常量」而不是查某一种写法：写成
     * `ifBlank{DEFAULT_SERVER}`（去掉空格）、或者换行包一层，行为一样是坏的，
     * 按文本匹配某种写法必漏。只认「这个名字出现在 serverBase 体内」——不管它被包成什么样。
     *
     * 同时要求它**走 customServer**：这是「存量兜底值当成没配过」的唯一入口，
     * 少了它，老用户升级上来会一直去连一台连不上的机器。
     *
     * 末尾那条「不许出现 hasServer」是**截取边界的自检**：`serverBase` 后面紧跟 `fun hasServer`，
     * 万一 `bodyOf` 的终止点失效、把下一个函数也吃进来，`contains("customServer")` 就可能被
     * 后面的代码满足，整条守护变松。这条断言让截宽了立刻红。
     */
    @Test
    fun serverBase不许再碰默认地址() {
        val body = codeOnly(bodyOf("fun serverBase", modelPath, minLen = 20))
        // 边界自检：截出来的必须只是 serverBase 那一行，不含下一个函数
        assertFalse("截取越界了：body 里出现了 hasServer，说明终止点没停住", body.contains("hasServer"))
        assertFalse(
            "serverBase 里不许出现 DEFAULT_SERVER（留空 = 单机模式，什么都不连）",
            body.contains("DEFAULT_SERVER"),
        )
        assertTrue(
            "serverBase 必须走 customServer（存量兜底值要被当成「没配过」）",
            body.contains("customServer"),
        )
    }
}
