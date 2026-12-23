package com.ruomu.well.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 落盘加密的降级行为。JVM 单测里没有 AndroidKeyStore（全是会抛
 * not-mocked 的桩），正好把「keystore 不可用时怎么办」钉死：
 *
 * - 没有 `enc.v1.` 前缀的值 = 老版本存下的明文，**必须原样返回**——
 *   这一条保证了从老版本升级上来的数据一个字节都不丢；
 * - 有前缀但解不开（JVM 上拿不到密钥）= null，调用方按「没有」处理；
 * - encrypt 拿不到密钥 = null，调用方退回明文存储。
 */
class AppCipherTest {

    @Test
    fun 老明文原样返回() {
        assertEquals("token-plain-123", AppCipher.decrypt("token-plain-123"))
        assertEquals("", AppCipher.decrypt(""))
        assertEquals("v2.100000.AAAA.BBBB", AppCipher.decrypt("v2.100000.AAAA.BBBB"))
    }

    @Test
    fun 密文格式解不开返回null() {
        // JVM 上 key() 拿不到密钥：认得格式也解不开，一律 null
        assertNull(AppCipher.decrypt("enc.v1.aaaa.bbbb"))
        assertNull(AppCipher.decrypt("enc.v1.aaaa"))
        assertNull(AppCipher.decrypt("enc.v1.."))
        assertNull(AppCipher.decrypt("enc.v1.!!!.bbb"))
    }

    @Test
    fun keystore不可用时加密退回明文() {
        // encrypt 返回 null = 调用方（secured()）存明文，数据绝不丢
        assertNull(AppCipher.encrypt("secret-token"))
        // 空串不加密也不算失败：secured("") 原样存空串
        assertEquals("", AppCipher.encrypt(""))
    }

    @Test
    fun 前缀判断不会误伤普通字符串() {
        // 前缀是 "enc.v1."（带点）："enc.v1" 这种没有点的值不算密文
        assertEquals("enc.v1", AppCipher.decrypt("enc.v1"))
        // 别的版本号前缀也不是本格式的密文：按老明文原样返回
        assertEquals("enc.v2.aa.bb", AppCipher.decrypt("enc.v2.aa.bb"))
    }
}
