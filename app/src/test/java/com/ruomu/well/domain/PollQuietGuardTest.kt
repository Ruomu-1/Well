package com.ruomu.well.domain

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * `pollOnce` 的四条**红线**的源码级守护（QA 变异测试发现漏网）。
 *
 * 为什么用这种「土」办法：这个工程没有 Robolectric，`WellViewModel` 要 `Application`，
 * 行为测不了，而 QA 做了一次变异——把 `commit(merged, quiet = true)` 改成 `quiet = false`，
 * **373 项测试全绿**。也就是说任何人心手一抖把那一行改回去，poll 每 5 秒就会把 sync 叫醒一次
 * （流量直接回到改造前），而 CI 一个字都不会说。
 *
 * 读源码文本断言代码形状不是好办法，但它对「某一行被改成危险值」这种事故最有效，
 * 而且成本只有十几行。**读不到源码必须 fail，不许静默跳过**——静默跳过等于没有守护。
 */
class PollQuietGuardTest {

    /** 相对 `app/` 的路径（AGP 跑单测时的工作目录就是 `app/`）。 */
    private val relPath = "src/main/java/com/ruomu/well/domain/WellViewModel.kt"

    // ---------------------------------------------------------------- 读源码

    private fun readSource(): String {
        // 两套候选路径：工作目录是 app/（AGP 默认）或工程根（某些 IDE 运行配置）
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
     * 截出 `marker` 所在的那个函数体（到下一个成员声明之前）。
     *
     * 顺带做一次**截取自检**：太短说明截取逻辑坏了（函数名被改、注释里先出现了 marker 之类），
     * 这时候必须 fail —— 否则「截到空字符串 → 没有 quiet = false → 绿」正是最坏的结果。
     */
    private fun bodyOf(marker: String): String {
        val source = readSource()
        val start = source.indexOf(marker)
        if (start < 0) fail("源码里找不到「$marker」：函数被改名或挪走了，守护测试失效。")
        var end = source.length
        for (next in listOf("\n    private suspend fun ", "\n    private fun ", "\n    fun ")) {
            val i = source.indexOf(next, start + marker.length)
            if (i in 0 until end) end = i
        }
        val body = source.substring(start, end)
        if (body.length <= 500) {
            fail("截出来的「$marker」函数体只有 ${body.length} 字符（应 > 500）：截取逻辑坏了，守护测试失效。")
        }
        return body
    }

    /**
     * 去掉 `//` 行注释后的「真代码」。
     *
     * **必须去掉**：这些断言用的是「文本里有没有某个字符串」，而注释里恰好会提到被禁的东西
     * （比如那行 `// quiet = true 是**硬要求**…`）。第一次做变异自检时实测到的洞是：
     * 把代码改成 `quiet = false`，注释里那句 `quiet = true` 仍然让「必须出现」那条变绿，
     * 4 条只有 1 条红——守护就漏了一半。去掉注释之后断言看的才是代码本身。
     *
     * 这个文件里没有含 `//` 的字符串字面量，所以逐行切第一个 `//` 就够，不需要真解析。
     */
    private fun codeOnly(body: String): String =
        body.lineSequence().joinToString("\n") { it.substringBefore("//") }

    // ---------------------------------------------------------------- 四条红线

    @Test
    fun pollOnce必须用quiet等于true写盘() {
        val code = codeOnly(bodyOf("private suspend fun pollOnce"))
        assertTrue(
            "pollOnce 的 commit 必须 quiet = true：否则 poll 每 5 秒会把 sync 叫醒，" +
                "流量回到改造前（poll 每 5 秒把 sync 叫醒）",
            code.contains("commit(merged, quiet = true)"),
        )
    }

    @Test
    fun pollOnce不许出现quiet等于false() {
        val code = codeOnly(bodyOf("private suspend fun pollOnce"))
        assertFalse(
            "pollOnce 的 commit 必须 quiet = true，不许出现 quiet = false：" +
                "那会让每 5 秒一次的 poll 触发一次 sync 推送：quiet 隔离就白做了",
            code.contains("quiet = false"),
        )
    }

    @Test
    fun pollOnce不许碰同步信号() {
        val code = codeOnly(bodyOf("private suspend fun pollOnce"))
        assertFalse(
            "poll 绝不能给同步循环发信号（函数体里不许出现 syncSignal）：" +
                "否则每 5 秒一次 poll = 每 5 秒一次 sync，流量回到改造前",
            code.contains("syncSignal"),
        )
    }

    @Test
    fun pollOnce不许调用mergeSync() {
        val code = codeOnly(bodyOf("private suspend fun pollOnce"))
        assertFalse(
            "poll 必须走 mergePoll：函数体里不许出现 mergeSync。" +
                "mergeSync 里 `partners = payload.partners` 是整份替换，而 poll 的回包没有伙伴视图，" +
                "走错一步就会把用户的伙伴名单和聊天一起清空（见 mergePoll 的 KDoc）",
            code.contains("mergeSync"),
        )
    }
}
