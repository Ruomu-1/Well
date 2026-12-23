package com.ruomu.well.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 版本号 / 服务政策版本：发布前容易被漏改的两处常量，用测试钉住。
 */
class VersionTest {

    @Test
    fun 当前版本号与版本码对齐() {
        // 版本名 Well-1.0，版本码 1（覆盖安装旧包会被系统拒绝，需卸载重装）
        assertEquals("Well-1.0", APP_VERSION)
        assertEquals(1, APP_VERSION_CODE)
    }

    @Test
    fun 服务政策为第一版() {
        assertEquals(1, PRIVACY_VERSION)
        assertTrue(PRIVACY_VERSION >= 1)
    }

    @Test
    fun 客户端协议版本为7() {
        assertEquals(7, CLIENT_API_VERSION)
    }
}
