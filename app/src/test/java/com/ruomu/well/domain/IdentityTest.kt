package com.ruomu.well.domain

import com.ruomu.well.data.Base64Url
import com.ruomu.well.data.Identity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 身份码与密码散列。密码这一块最怕「两边算出来不一样」——
 * 服务器说密码对、手机说不对，人就进不去了。所以这里用 RFC 的公开测试向量对答案。
 */
class IdentityTest {

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun pbkdf2_对得上标准测试向量_1次迭代() {
        val out = Identity.pbkdf2("password".toByteArray(), "salt".toByteArray(), 1, 32)
        assertEquals("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b", hex(out))
    }

    @Test
    fun pbkdf2_对得上标准测试向量_2次迭代() {
        val out = Identity.pbkdf2("password".toByteArray(), "salt".toByteArray(), 2, 32)
        assertEquals("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43", hex(out))
    }

    @Test
    fun pbkdf2_输出长度按需要截断() {
        assertEquals(16, Identity.pbkdf2("a".toByteArray(), "b".toByteArray(), 2, 16).size)
        assertEquals(40, Identity.pbkdf2("a".toByteArray(), "b".toByteArray(), 2, 40).size)
    }

    @Test
    fun 散列串格式与服务器一致() {
        val hash = Identity.hashPassword("demo-pass-1", ByteArray(16) { 7 }, 1000)
        val parts = hash.split('.')
        assertEquals(4, parts.size)
        assertEquals("v2", parts[0])
        assertEquals("1000", parts[1])
        assertTrue("盐应该是 16 字节 base64url", Base64Url.decode(parts[2])!!.size == 16)
        assertTrue("散列应该是 32 字节", Base64Url.decode(parts[3])!!.size == 32)
    }

    @Test
    fun 同一个密码同一个盐_结果稳定() {
        val a = Identity.hashPassword("abc123", ByteArray(16) { 1 }, 500)
        val b = Identity.hashPassword("abc123", ByteArray(16) { 1 }, 500)
        assertEquals(a, b)
    }

    @Test
    fun 不同的盐_结果不同但都能核对通过() {
        val a = Identity.hashPassword("abc123", ByteArray(16) { 1 }, 500)
        val b = Identity.hashPassword("abc123", ByteArray(16) { 2 }, 500)
        assertTrue(a != b)
        assertTrue(Identity.verifyPassword(a, "abc123"))
        assertTrue(Identity.verifyPassword(b, "abc123"))
    }

    @Test
    fun 密码不对_核对失败() {
        val hash = Identity.hashPassword("demo-pass-1", ByteArray(16) { 3 }, 500)
        assertFalse(Identity.verifyPassword(hash, "demo-pass-15"))
        assertFalse(Identity.verifyPassword(hash, "test123"))
        assertFalse(Identity.verifyPassword(hash, ""))
    }

    @Test
    fun 散列串坏了_返回false不抛异常() {
        assertFalse(Identity.verifyPassword("", "abc123"))
        assertFalse(Identity.verifyPassword("不是散列", "abc123"))
        assertFalse(Identity.verifyPassword("v2.0.aaa.bbb", "abc123"))
        assertFalse(Identity.verifyPassword("v2.1000.!!!!.bbb", "abc123"))
        assertFalse(Identity.verifyPassword("v3.1000.aaa.bbb", "abc123"))
    }

    @Test
    fun 老的弱格式v1一律不认() {
        // 网页版老格式：v1.<djb2 的 36 进制>.<密码长度>。
        // 本机核对不再认它（无盐 djb2 离线秒破）：一律 false，
        // 让存量账号走「重新登录」——服务端仍保留 v1 核对、登录成功时自动升级成 v2。
        assertFalse(Identity.verifyPassword("v1.1acgrl.7", "legacy1"))
        assertFalse(Identity.verifyPassword("v1.1acgrl.7", "legacy2"))
        assertFalse(Identity.verifyPassword("v1.1acgrl.7", ""))
    }

    @Test
    fun base64url_编码解码往返() {
        val data = byteArrayOf(0, 1, 2, 250.toByte(), 255.toByte(), 64, 63)
        val text = Base64Url.encode(data)
        assertTrue("不能出现 url 不安全的字符：$text", !text.contains('+') && !text.contains('/') && !text.contains('='))
        assertTrue(data.contentEquals(Base64Url.decode(text)))
    }

    @Test
    fun base64url_已知值() {
        assertEquals("aGk", Base64Url.encode("hi".toByteArray()))
        assertEquals("hi", String(Base64Url.decode("aGk")!!))
    }

    @Test
    fun base64url_坏字符返回null() {
        assertNull(Base64Url.decode("a+b"))
        assertNull(Base64Url.decode("a/b"))
        assertNull(Base64Url.decode("abcde"))
    }

    @Test
    fun 身份码长度与字符集() {
        repeat(50) {
            val code = Identity.generateCode(Random(it))
            assertEquals(8, code.length)
            assertTrue("只允许字母表和 2-9：$code", code.all { c -> c in Identity.ALPHABET })
            assertTrue(Identity.isValidCode(code))
        }
    }

    @Test
    fun 身份码不含容易认错的字符() {
        repeat(200) {
            val code = Identity.generateCode(Random(it))
            assertFalse("不能出现 I / O / 0 / 1：$code", code.any { c -> c == 'I' || c == 'O' || c == '0' || c == '1' })
        }
    }

    @Test
    fun 身份码整理_小写空格连字符都能救回来() {
        assertEquals("K7M2QP4X", Identity.normalizeCode("k7m2qp4x"))
        assertEquals("K7M2QP4X", Identity.normalizeCode(" k7m2-qp4x "))
        assertEquals("K7M2QP4X", Identity.normalizeCode("K7M2QP4XZZZ"))
        assertEquals("", Identity.normalizeCode("中文"))
    }

    @Test
    fun 身份码校验_长度和字符集都要对() {
        assertTrue(Identity.isValidCode("K7M2QP4X"))
        assertFalse(Identity.isValidCode("K7M2QP4"))
        assertFalse(Identity.isValidCode("k7m2qp4x"))
        assertFalse(Identity.isValidCode("K7M2QP4O"))
        assertFalse(Identity.isValidCode("K7M2QP40"))
    }

    @Test
    fun 手机号校验() {
        assertTrue(Identity.isValidPhone("13800001111"))
        assertFalse(Identity.isValidPhone("1380000111"))
        assertFalse(Identity.isValidPhone("23800001111"))
        assertFalse(Identity.isValidPhone("138000011112"))
        assertFalse(Identity.isValidPhone("138 0000 1111"))
    }

    @Test
    fun 迭代次数离谱的散列串直接当不认识() {
        // 本机数据被改成「跑十亿轮」时，不能照着跑（那会把界面卡死），要立刻判为不匹配
        assertFalse(Identity.verifyPassword("v2.999999999.AAAA.BBBB", "x"))
        assertFalse(Identity.verifyPassword("v2.3000000.AAAA.BBBB", "x"))
        assertFalse(Identity.verifyPassword("v2.0.AAAA.BBBB", "x"))
        // 正常范围的迭代次数仍然照常核对
        val ok = Identity.hashPassword("abc123", ByteArray(16) { 3 }, 500)
        assertTrue(Identity.verifyPassword(ok, "abc123"))
    }
}
