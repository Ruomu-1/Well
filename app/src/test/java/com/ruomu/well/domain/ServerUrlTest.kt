package com.ruomu.well.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 服务器地址校验。
 * 以前只判断「以 http:// 开头」，`http://` 这种没有主机名的也能存进去，之后同步永久失败。
 */
class ServerUrlTest {

    @Test
    fun 正常的局域网与公网地址都能用() {
        assertTrue(isUsableServerUrl("http://192.168.1.20:8787"))
        assertTrue(isUsableServerUrl("https://well.example.com"))
    }

    /**
     * 本机地址不可用：**手机自己的地址不再能用**。
     *
     * 包括 `http://127.0.0.1:8787`、`http://localhost:8787/` 这类地址。
     * 「只能无线」之后本机地址没有意义：手机上的 127.0.0.1 就是手机自己，8787 上什么都没有；
     * 而且它还会被 [customServer] 当成「存量兜底值」吞成空——用户填完看着像没保存成功。
     * 所以需求改成明确拒绝、并提示改填服务器地址（局域网或公网域名），断言按新口径写。
     */
    @Test
    fun 手机自己的地址不再能用() {
        assertFalse(isUsableServerUrl("http://127.0.0.1:8787"))
        assertFalse(isUsableServerUrl("http://localhost:8787/"))
        // 整个 127/8 段都是环回，不只是 127.0.0.1
        assertFalse(isUsableServerUrl("http://127.1.2.3:8787"))
        assertFalse(isUsableServerUrl("http://[::1]:8787"))
    }

    @Test
    fun 只有协议头没有主机名要拦住() {
        assertFalse(isUsableServerUrl("http://"))
        assertFalse(isUsableServerUrl("https://"))
        assertFalse(isUsableServerUrl("http://:8787"))
    }

    @Test
    fun 别的协议拦住() {
        assertFalse(isUsableServerUrl("ftp://192.168.1.20:21"))
        assertFalse(isUsableServerUrl("192.168.1.20:8787"))
        assertFalse(isUsableServerUrl("javascript:alert(1)"))
    }

    @Test
    fun 乱七八糟的输入不抛异常_只返回不能用() {
        assertFalse(isUsableServerUrl(""))
        assertFalse(isUsableServerUrl("   "))
        assertFalse(isUsableServerUrl("http://a b c"))
        assertFalse(isUsableServerUrl("http://[::1"))
    }
}
