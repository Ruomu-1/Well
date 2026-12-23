package com.ruomu.well.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「没配过就不算配过」（口径在收紧）。
 *
 * 以前存盘时用 [DEFAULT_SERVER] 兜底，于是「服务器地址」面板永远预填着
 * `http://127.0.0.1:8787`——一个从没配过服务器的人看到一串真实地址，
 * 会以为 App 已经连着某台机器。现在只认用户真填过的：
 * 空串 = 没配过，**就是单机模式**（不再「联网时回落到默认值」：
 * 没填地址就什么都不连，等用户自己填；存量那个兜底值仍按「没配过」处理）。
 */
class ServerDefaultTest {

    @Test
    fun `默认地址不算用户配过`() {
        assertEquals("", customServer(DEFAULT_SERVER))
    }

    @Test
    fun `两端空格也算没配过`() {
        assertEquals("", customServer("  $DEFAULT_SERVER  "))
    }

    @Test
    fun `自己填的地址原样留下`() {
        assertEquals("http://192.168.1.20:8787", customServer("http://192.168.1.20:8787"))
        assertEquals("https://well.example.com", customServer(" https://well.example.com "))
    }

    /**
     * 空串 = 没配过 = 单机模式：`serverBase` 不再回落到 [DEFAULT_SERVER]。
     *
     * `serverBase` 里那句 `.ifBlank { DEFAULT_SERVER }` 已经删掉，
     * 所以「空 → 默认值」不再成立。
     * 存量那个兜底值仍然是「没配过」（数据迁移，见 [customServer]）。
     */
    @Test
    fun `没配过就是单机模式`() {
        assertEquals("", serverBase(""))
        assertEquals("", serverBase("   "))
        assertEquals("", serverBase(DEFAULT_SERVER))
    }

    @Test
    fun `配过就用配的那个`() {
        assertEquals("http://192.168.1.20:8787", serverBase("http://192.168.1.20:8787"))
    }
}
