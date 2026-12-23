package com.ruomu.well.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「检查更新 / 问题反馈」的纯函数测试。
 *
 * Well-1.0 起客户端不内置任何固定站点：所有地址都由用户配置传入，
 * 因此下面的站点一律用示例域名 `https://well.example` 代替。
 * 只测能在 JVM 上跑的部分：版本名比较、判新、拼地址、大小格式化。
 * `parseProductsJson`（用 `org.json`）不在这里——JVM 单测里 `org.json` 是空壳，
 * 真拿它测等于测一个假的实现（见 `QuotaTest` 的同类说明）。
 */
class UpdateTest {

    private val base = "https://well.example"

    private fun site(
        version: String = "1.0",
        code: Int = 0,
        size: Long = 9_039_181L,
        date: String = "2026-12-22",
        download: String = "download/Well-v1.0.apk",
        key: String = "well",
    ) = SiteProduct(
        key = key,
        versionName = version,
        versionCode = code,
        sizeBytes = size,
        dateText = date,
        downloadUrl = download,
    )

    // ---------------------------------------------------------------- 版本名比较

    @Test
    fun `十位比个位大`() {
        assertEquals(1, compareNames("0.9.10", "0.9.9"))
    }

    @Test
    fun `小版本递增`() {
        assertEquals(1, compareNames("0.9.7", "0.9.6"))
    }

    @Test
    fun `大版本优先于小版本的所有位`() {
        assertEquals(1, compareNames("1.0", "0.9.99"))
    }

    @Test
    fun `字面相同返回零`() {
        assertEquals(0, compareNames("0.9.7", "0.9.7"))
    }

    @Test
    fun `排位相同但写法不同也算相等`() {
        assertEquals(0, compareNames("1.0", "1.0.0"))
    }

    @Test
    fun `带前缀v不影响`() {
        assertEquals(0, compareNames("v0.9.7", "0.9.7"))
    }

    @Test
    fun `带Well前缀也能按数字比较`() {
        assertEquals(0, compareNames("Well-1.0", "1.0"))
        assertEquals(1, compareNames("Well-1.0", "0.9.99"))
        assertEquals(-1, compareNames("Well-1.0", "Well-1.1"))
    }

    @Test
    fun `预发布低于正式版`() {
        assertTrue(compareNames("0.9.7-beta2", "0.9.7") < 0)
        assertTrue(compareNames("0.9.7", "0.9.7-beta2") > 0)
    }

    @Test
    fun `缺的段当零`() {
        assertTrue(compareNames("1.0", "1.0.1") < 0)
    }

    // ---------------------------------------------------------------- 判新

    @Test
    fun `版本名更新就是有新版本`() {
        val r = decide(site(version = "Well-1.1"), "Well-1.0", 1, base)
        assertTrue(r is UpdateResult.Newer)
        assertEquals("Well-1.1", (r as UpdateResult.Newer).info.versionName)
    }

    @Test
    fun `下载地址转成绝对`() {
        val r = decide(site(version = "Well-1.0", download = "download/Well-v1.0.apk"), "0.9.9", 50, base)
        val url = (r as UpdateResult.Newer).info.downloadUrl
        assertEquals("https://well.example/download/Well-v1.0.apk", url)
        // 不再带任何分享码 / 查询参数（原先指向固定站点的私有设施已全部删除）
        assertFalse(url.contains("sharecode"))
    }

    @Test
    fun `名字相同但数字版本号更大也判已最新`() {
        // 站点忘了把 latest_version 跟着升，只改了数字：宁可漏提示，也不要让人下载到同一个包
        val r = decide(site(version = "Well-1.0", code = 99), "Well-1.0", 1, base)
        assertTrue(r is UpdateResult.Latest)
    }

    @Test
    fun `名字更旧但数字更大也判已最新`() {
        val r = decide(site(version = "Well-0.9", code = 99), "Well-1.0", 1, base)
        assertTrue(r is UpdateResult.Latest)
    }

    @Test
    fun `排位相同靠数字版本号分高低`() {
        val newer = decide(site(version = "1.0.0", code = 20), "1.0", 16, base)
        assertTrue(newer is UpdateResult.Newer)

        val same = decide(site(version = "1.0.0", code = 16), "1.0", 16, base)
        assertTrue(same is UpdateResult.Latest)
    }

    @Test
    fun `站点版本更旧判已最新`() {
        val r = decide(site(version = "0.9.6"), "0.9.7", 16, base)
        assertTrue(r is UpdateResult.Latest)
        assertEquals("0.9.6", (r as UpdateResult.Latest).versionName)
    }

    @Test
    fun `没有latest_code也能判新`() {
        val r = decide(site(version = "0.9.10", code = 0), "0.9.9", 16, base)
        assertTrue(r is UpdateResult.Newer)
    }

    @Test
    fun `清单里没有Well这一条`() {
        val r = decide(null, "0.9.7", 16, base)
        assertTrue(r is UpdateResult.Failed)
        assertTrue((r as UpdateResult.Failed).message.contains("没找到"))
    }

    @Test
    fun `没写版本号`() {
        val r = decide(site(version = "  "), "0.9.7", 16, base)
        assertTrue(r is UpdateResult.Failed)
        assertTrue((r as UpdateResult.Failed).message.contains("版本号"))
    }

    @Test
    fun `没给下载地址`() {
        val r = decide(site(version = "0.9.8", download = ""), "0.9.7", 16, base)
        assertTrue(r is UpdateResult.Failed)
        assertTrue((r as UpdateResult.Failed).message.contains("下载地址"))
    }

    @Test
    fun `配置了站点时清单里的相对下载地址也能判新`() {
        val r = decide(site(version = "0.9.8", download = "download/Well-v0.9.8.apk"), "0.9.7", 16, base)
        assertTrue(r is UpdateResult.Newer)
        assertTrue((r as UpdateResult.Newer).info.downloadUrl.startsWith("https://well.example/download/Well-v0.9.8.apk"))
    }

    @Test
    fun `别的域名的下载地址即使配置过站点也不装`() {
        // 站点被换 / 被劫持时，这条保证「检查更新」不会变成任意 APK 的入口
        val r = decide(site(version = "0.9.8", download = "https://evil.example/Well.apk"), "0.9.7", 16, base)
        assertTrue(r is UpdateResult.Failed)
    }

    @Test
    fun `站点地址为空时不拼地址也不判新`() {
        val r = decide(site(version = "Well-1.1"), "Well-1.0", 1, "")
        assertTrue(r is UpdateResult.Failed)
    }

    // ---------------------------------------------------------------- 拼地址

    @Test
    fun `根相对路径`() {
        assertEquals(
            "https://well.example/data/products.json",
            updateUrl("/data/products.json", base),
        )
    }

    @Test
    fun `相对路径补斜杠`() {
        assertEquals(
            "https://well.example/well.html",
            updateUrl("well.html", base),
        )
    }

    @Test
    fun `已有查询串原样保留`() {
        assertEquals(
            "https://well.example/data/x.json?sort=1",
            updateUrl("data/x.json?sort=1", base),
        )
    }

    @Test
    fun `完整地址原样使用`() {
        assertEquals(
            "https://other.example/a.apk",
            updateUrl("https://other.example/a.apk", base),
        )
    }

    @Test
    fun `站点地址或路径为空时返回空串`() {
        assertEquals("", updateUrl("/data/products.json", ""))
        assertEquals("", updateUrl("/data/products.json", "   "))
        assertEquals("", updateUrl("  ", base))
    }

    @Test
    fun `站点地址首尾空格与结尾斜杠被归一化`() {
        assertEquals("https://well.example/well.html", updateUrl("/well.html", "  https://well.example/  "))
    }

    // ---------------------------------------------------------------- 下载地址与文件名

    @Test
    fun `只接受配置站点的https下载地址`() {
        assertTrue(downloadUrlAllowed("https://well.example/download/Well-v1.0.apk", base))
        // 换域名：站点一旦给出别人的地址，等于把「装什么包」交给了别人
        assertFalse(downloadUrlAllowed("https://evil.example/Well.apk", base))
        // 降级成 http：内容可被中途替换
        assertFalse(downloadUrlAllowed("http://well.example/download/Well-v1.0.apk", base))
        assertFalse(downloadUrlAllowed("not a url", base))
        // 没配站点时任何地址都不放行
        assertFalse(downloadUrlAllowed("https://well.example/download/Well-v1.0.apk", ""))
    }

    @Test
    fun `配置的站点本身是http时下载仍必须是https`() {
        // 内网 http 源只能查到版本，自动安装那条链路仍然只认 https
        assertFalse(downloadUrlAllowed("http://192.168.1.20:9000/Well.apk", "http://192.168.1.20:9000"))
        assertFalse(downloadUrlAllowed("https://192.168.1.20:9000/Well.apk", "http://192.168.1.20:9000"))
    }

    @Test
    fun `版本名里的路径符号被清掉`() {
        assertEquals("Well-v0.9.8.apk", apkFileName("0.9.8"))
        // 站点写这种版本名时，不能让它把文件写到缓存目录外面去
        val evil = apkFileName("../../well")
        assertTrue(!evil.contains('/') && !evil.contains('\\') && !evil.contains(".."))
        assertEquals("Well-vnew.apk", apkFileName("   "))
        // 电话簿里塞超长版本名也不该拼出畸形文件名
        assertTrue(apkFileName("9".repeat(200)).length < 64)
    }

    @Test
    fun `版本名已带Well前缀时不重复叠加`() {
        assertEquals("Well-1.0.apk", apkFileName("Well-1.0"))
        assertEquals("Well-1.0.apk", apkFileName("well-1.0"))
    }

    // ---------------------------------------------------------------- 冷启动该不该查

    @Test
    fun `开关开着又配了更新站点每次打开都查`() {
        assertTrue(shouldAutoCheck(autoOn = true, hasBase = true))
    }

    @Test
    fun `关掉开关就不查`() {
        assertFalse(shouldAutoCheck(autoOn = false, hasBase = true))
    }

    @Test
    fun `没配更新站点就不查`() {
        // 源码编译的包默认没配任何站点：一个请求都不该发
        assertFalse(shouldAutoCheck(autoOn = true, hasBase = false))
    }

    // ---------------------------------------------------------------- 大小

    @Test
    fun `安装包大小显示成MB`() {
        assertEquals("8.6 MB", formatSize(9_039_181L))
    }

    @Test
    fun `刚好一兆`() {
        assertEquals("1.0 MB", formatSize(1024L * 1024L))
    }

    @Test
    fun `不足一兆用KB`() {
        assertEquals("500 KB", formatSize(500L * 1024L))
    }

    @Test
    fun `不知道大小`() {
        assertEquals("大小未知", formatSize(0L))
    }

    // ---------------------------------------------------------------- 反馈页地址（Well-1.0：单独选填）

    @Test
    fun `反馈页地址带上版本和系统`() {
        assertEquals(
            "https://well.example/feedback.html?ver=Well-1.0&os=Android",
            feedbackUrl("https://well.example/feedback.html", "Well-1.0"),
        )
    }

    @Test
    fun `反馈页本来带查询串就用与号连接`() {
        assertEquals(
            "https://well.example/form?src=app&ver=Well-1.0&os=Android",
            feedbackUrl("https://well.example/form?src=app", "Well-1.0"),
        )
    }

    @Test
    fun `没填反馈页地址返回空串`() {
        assertEquals("", feedbackUrl("", "Well-1.0"))
        assertEquals("", feedbackUrl("   ", "Well-1.0"))
    }

    @Test
    fun `反馈页地址不让人塞进别的参数`() {
        val u = feedbackUrl("https://well.example/feedback.html", "0.9.8&os=Windows", "Android")
        assertTrue(u.startsWith("https://well.example/feedback.html?ver=0.9.8osWindows"))
        assertEquals(1, u.count { it == '&' })
        assertTrue(u.endsWith("&os=Android"))
    }

    @Test
    fun `留空的反馈页地址解析成空串`() {
        assertEquals("", resolveFeedbackUrl(""))
        assertEquals("", resolveFeedbackUrl("   "))
        assertEquals("https://well.example/feedback.html", resolveFeedbackUrl("  https://well.example/feedback.html  "))
    }

    // ---------------------------------------------------------------- 更新站点地址（Well-1.0：无内置兜底）

    @Test
    fun `更新地址留空就是未配置`() {
        assertEquals("", resolveUpdateBase(""))
        // 只有空白也算没填（用户在输入框里敲了空格）
        assertEquals("", resolveUpdateBase("   "))
    }

    @Test
    fun `更新地址填了就削掉首尾空格用`() {
        assertEquals("https://a.b/c", resolveUpdateBase("  https://a.b/c  "))
        assertEquals("http://192.168.1.20:9000", resolveUpdateBase("http://192.168.1.20:9000"))
    }

    @Test
    fun `单测用示例地址不是任何真实站点`() {
        // 防止以后有人随手把旧站点的域名写回代码：整个仓库（含单测）不应再指向任何固定站点
        assertFalse(base.contains("workbuddy") || base.contains("ruomu"))
    }

    // ---------------------------------------------------------------- 安装包验签旗标

    @Test
    fun `读安装包档案的签名在_Android9和10_必须并上旧旗标`() {
        // API 28/29 的 getPackageArchiveInfo 只在带 GET_SIGNATURES 时才收集证书；
        // 只传新旗标会把正版包读成「没有签名」，进而误报「签名不是同一个」
        val both = 0x08000000 or 0x00000040
        assertEquals(both, archiveInfoFlags(28))
        assertEquals(both, archiveInfoFlags(29))
        // 更高版本保持两个旗标一起带（Android 13 部分机型也有只认旧旗标的回退）
        assertEquals(both, archiveInfoFlags(33))
        assertEquals(both, archiveInfoFlags(36))
        // Android 8 及以下没有新旗标，只能用旧的
        assertEquals(0x00000040, archiveInfoFlags(27))
    }
}
