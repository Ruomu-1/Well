package com.ruomu.well.data

import com.ruomu.well.domain.isUsableServerUrl
import com.ruomu.well.domain.serverUrlErrorText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 服务器地址的两层语义。
 *
 * 这一版把「没填地址」从「落到 127.0.0.1 数据线默认值」改成「单机模式」：
 * - [customServer] 只做一件事——认出存量数据里那个兜底值，当成「没配过」；
 * - [serverBase] **不再兜底**，空就是空；
 * - [hasServer] 给界面和两条循环用，决定要不要联网。
 *
 * 这三条是这次改造的地基：任何一条回到「有默认值」，App 就会在没有服务器时
 * 每 5 秒去连一个不存在的地址。
 */
class ServerAddressTest {

    @Test
    fun 空地址就是空_不再有兜底() {
        assertEquals("", serverBase(""))
        // 只有空白也算空（用户在输入框里敲了几个空格）
        assertEquals("", serverBase("   "))
        assertEquals("", serverBase("\t\n"))
    }

    @Test
    fun 填了地址就原样用() {
        assertEquals("http://192.168.1.20:8787", serverBase("http://192.168.1.20:8787"))
        // 首尾空格要削掉，否则拼出来的 URL 带空格，URL() 会抛异常
        assertEquals("http://192.168.1.20:8787", serverBase("  http://192.168.1.20:8787  "))
        assertEquals("https://well.example.com", serverBase("https://well.example.com"))
    }

    @Test
    fun 存量数据里的默认地址当成没配过() {
        // 老存盘时用默认值兜底，那个值只可能是程序写进去的，用户不会手打一遍
        assertEquals("", customServer(DEFAULT_SERVER))
        assertEquals("", serverBase(DEFAULT_SERVER))
        // 带空格的那种脏数据也要认出来
        assertEquals("", serverBase(" $DEFAULT_SERVER "))
        // 但用户自己填了别的地址不能被当成默认值吃掉
        assertEquals("http://192.168.1.20:8787", customServer("http://192.168.1.20:8787"))
    }

    @Test
    fun hasServer三态() {
        // 没填（空 / 只有空格 / 存量默认值）→ false = 单机模式
        assertFalse(hasServer(""))
        assertFalse(hasServer("   "))
        assertFalse(hasServer(DEFAULT_SERVER))
        // 填了真的地址 → true
        assertTrue(hasServer("http://192.168.1.20:8787"))
        assertTrue(hasServer("https://well.example.com"))
    }

    /**
     * 「只能无线」之后，手机自己的地址要明确拒绝。
     *
     * 不只是「反正是白填」：`127.0.0.1` 会被 [customServer] 当成存量兜底值吞成空，
     * 用户填完点保存，面板上看不出任何变化，会以为 App 坏了。所以校验层直接拦住，
     * 并且给一句「该填什么」的人话（见 [serverUrlErrorText]）。
     */
    @Test
    fun 手机自己的四种写法都不让填() {
        assertFalse(isUsableServerUrl("http://127.0.0.1:8787"))
        assertFalse(isUsableServerUrl("http://localhost:8787"))
        assertFalse(isUsableServerUrl("http://[::1]:8787"))
        // 整个 127/8 段都是环回，不能只挡 127.0.0.1 一个
        assertFalse(isUsableServerUrl("http://127.1.2.3:8787"))
        // 大小写不敏感：用户在手机上打 LocalHost 也算
        assertFalse(isUsableServerUrl("http://LocalHost:8787"))
    }

    @Test
    fun 局域网公网和链路本地照旧放行() {
        assertTrue(isUsableServerUrl("http://192.168.1.20:8787"))
        assertTrue(isUsableServerUrl("https://well.example.com"))
        // 169.254/16 是链路本地地址（没路由器直连也能用），不是环回，别误伤
        assertTrue(isUsableServerUrl("http://169.254.1.1:8787"))
    }

    @Test
    fun 填本机地址时的提示是让他改填电脑地址() {
        val loopback = serverUrlErrorText("http://127.0.0.1:8787")
        assertTrue(loopback.contains("不能填手机自己的地址"))
        // 提示里的示例改成 https 域名（产品不再按「局域网 / 公网」二分），
        // 断言跟着换示例，但「必须给出一个能照抄的地址」这条语义不放松。
        assertTrue(loopback.contains("请填服务器地址"))
        assertTrue(loopback.contains("https://well.example.com"))
        // 格式错的另一句：两种错的改法不一样，不能共用同一句提示
        val malformed = serverUrlErrorText("http://")
        assertTrue(malformed.contains("地址要写成"))
        assertTrue(malformed.contains("https://域名"))
        assertTrue(malformed.contains("https://well.example.com"))
        assertFalse(malformed.contains("手机自己"))
        // 空地址合法（= 单机模式），不该弹任何错误
        assertEquals("", serverUrlErrorText(""))
        assertEquals("", serverUrlErrorText("   "))
        assertEquals("", serverUrlErrorText("http://192.168.1.20:8787"))
        // 用户手打一遍「存量兜底值」也要给提示，不能因为 customServer 会把它吞成空就不吭声
        assertTrue(serverUrlErrorText(DEFAULT_SERVER).contains("手机自己"))
    }
}
