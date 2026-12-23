package com.ruomu.well.domain

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 两处「界面告诉人什么」的源码级守护。
 *
 * 为什么又是读源码：这两条都是**在真机上才能看见**的毛病，任何行为测试都测不出来——
 * ① 面板壳的修饰符顺序写反，键盘一弹按钮躲到键盘后面，编译、单测、逻辑全绿；
 * ② 消息页那行字只认 sync，poll 连败也不翻红，只有真的停一台服务器等 45 秒才看得见。
 * 两条都已经在真机上栽过一次，所以各钉一条形状断言。
 *
 * 读不到源码必须 fail，不许静默跳过。
 */
class SheetKeyboardGuardTest {

    private fun read(rel: String): String {
        val candidates = listOf(File(rel), File("../app/$rel"))
        for (f in candidates) if (f.isFile) return f.readText()
        fail("找不到 $rel（试过：${candidates.joinToString { it.absolutePath }}）。守护测试读不到源码就是失效。")
        throw IllegalStateException("unreachable")
    }

    /** 去掉 `//` 行注释后的真代码（注释里会提到被禁/被要求的写法）。 */
    private fun codeOnly(src: String): String =
        src.lineSequence().joinToString("\n") { it.substringBefore("//") }

    @Test
    fun 面板壳的键盘让位必须在heightIn外面() {
        val code = codeOnly(read("src/main/java/com/ruomu/well/ui/sheet/AppSheet.kt"))
        val ime = code.indexOf(".sheetImePadding()")
        val h = code.indexOf(".heightIn(max = maxHeight)")
        assertTrue("AppSheet 里找不到 .sheetImePadding()：面板不再给键盘让位了", ime >= 0)
        assertTrue("AppSheet 里找不到 .heightIn(max = maxHeight)", h >= 0)
        assertTrue(
            "键盘让位必须写在 heightIn **前面（外面）**：写在里面时高度先被夹到 85%，" +
                "键盘的空当只能从这块高度里抠出来，面板不上移、保存按钮落在键盘后面，" +
                "点了没反应也不报错",
            ime < h,
        )
        // 必须减去 Scaffold 底栏已让出的高度，否则会多抬 80dp 露灰带
        assertTrue(
            "sheetImePadding 必须用 LocalSheetBottomInset 扣掉底栏高度",
            code.contains("LocalSheetBottomInset.current") &&
                code.contains("WindowInsets.ime.getBottom"),
        )
        val app = codeOnly(read("src/main/java/com/ruomu/well/ui/WellApp.kt"))
        assertTrue(
            "WellApp 必须把 Scaffold 内边距的底部高度提供给面板（LocalSheetBottomInset）",
            app.contains("LocalSheetBottomInset provides inner.calculateBottomPadding()"),
        )
    }

    @Test
    fun 消息页状态行必须看poll掉线标记() {
        val code = codeOnly(read("src/main/java/com/ruomu/well/ui/screen/PartnersScreen.kt"))
        assertTrue(
            "消息页那行绿字必须同时看 vm.pollOffline：只认 syncState 的话，" +
                "服务器停了 45 秒界面还是绿的",
            code.contains("vm.pollOffline"),
        )
    }
}
