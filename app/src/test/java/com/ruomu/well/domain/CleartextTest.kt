package com.ruomu.well.domain

import com.ruomu.well.data.cleartextAllowed
import com.ruomu.well.data.loopbackHost
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 明文 HTTP 的放行范围：只给自己家（环回 + 私网）。
 * 这一条是「公网地址不许走 http」的唯一一道门（系统层面的配置没法按网段写），
 * 写错了要么公网裸奔、要么局域网连不上，所以单测钉死。
 *
 * [loopbackHost] 是更紧的一档：带密码的请求（登录 / 注册 / 注销）
 * 明文只认环回——私网虽是自己家，但同网的任何人都能抓到明文密码。
 */
class CleartextTest {

    @Test
    fun 环回地址允许明文() {
        assertTrue(cleartextAllowed("127.0.0.1"))
        assertTrue(cleartextAllowed("127.0.0.53"))
        assertTrue(cleartextAllowed("localhost"))
        assertTrue(cleartextAllowed("LOCALHOST"))
        assertTrue(cleartextAllowed("::1"))
        assertTrue("URL 里的 IPv6 带方括号", cleartextAllowed("[::1]"))
    }

    @Test
    fun 私网地址允许明文() {
        assertTrue(cleartextAllowed("192.168.1.20"))
        assertTrue(cleartextAllowed("10.0.0.5"))
        assertTrue(cleartextAllowed("172.16.0.1"))
        assertTrue(cleartextAllowed("172.31.255.254"))
        assertTrue(cleartextAllowed("169.254.1.1"))
    }

    @Test
    fun 公网地址与域名一律不允许() {
        assertFalse(cleartextAllowed("8.8.8.8"))
        assertFalse(cleartextAllowed("1.1.1.1"))
        assertFalse(cleartextAllowed("172.32.0.1"))
        assertFalse(cleartextAllowed("172.15.0.1"))
        assertFalse(cleartextAllowed("192.169.0.1"))
        assertFalse(cleartextAllowed("well.example.com"))
        assertFalse(cleartextAllowed("abc"))
        assertFalse(cleartextAllowed(""))
    }

    @Test
    fun 写法不对的地址不许明文() {
        assertFalse(cleartextAllowed("192.168.1.300"))
        assertFalse(cleartextAllowed("192.168.1"))
        assertFalse(cleartextAllowed("192.168.1.1.1"))
        assertFalse(cleartextAllowed("192.168.-1.1"))
    }

    // ------------------------------------------------------------ loopbackHost（带密码请求的明文门槛）

    @Test
    fun 环回才算loopback() {
        assertTrue(loopbackHost("127.0.0.1"))
        assertTrue(loopbackHost("127.0.0.53"))
        assertTrue(loopbackHost("localhost"))
        assertTrue(loopbackHost("LOCALHOST"))
        assertTrue(loopbackHost("::1"))
        assertTrue(loopbackHost("[::1]"))
    }

    @Test
    fun 私网和公网都不算loopback() {
        // 带密码的请求在私网 http 上会被拒：这一档必须和 cleartextAllowed 拉开差距
        assertFalse(loopbackHost("192.168.1.20"))
        assertFalse(loopbackHost("10.0.0.5"))
        assertFalse(loopbackHost("172.16.0.1"))
        assertFalse(loopbackHost("169.254.1.1"))
        assertFalse(loopbackHost("8.8.8.8"))
        assertFalse(loopbackHost("well.example.com"))
    }

    @Test
    fun 写法不对的不算loopback() {
        assertFalse(loopbackHost("127.0.0.300"))
        assertFalse(loopbackHost("127.0.0"))
        assertFalse(loopbackHost("127.0.0.1.1"))
        assertFalse(loopbackHost("128.1.1.1"))
        assertFalse(loopbackHost(""))
    }
}
