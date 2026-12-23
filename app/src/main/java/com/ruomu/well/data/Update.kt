package com.ruomu.well.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlin.math.roundToInt

/**
 * 自建的「更新 / 反馈站点」客户端侧：只负责「有没有新版本」和「打开详情页 / 反馈页」，
 * 和用户自己的数据服务器完全无关。
 *
 * 应用里**不内置任何站点地址**：由使用者在服务器面板（长按「我的 → 版本」打开）的
 * 「更新站点地址」里自己填写；留空时不发任何请求，界面直接提示去配置。
 * 问题反馈页地址是单独选填的一项，留空时「我的」页不显示「问题反馈」入口。
 * 源码公开发布后，站点地址、下载页、反馈页全部由使用该项目的人自行搭建。
 *
 * 自建站点按下面这套路径放文件即可（目录结构就是功能约定）：
 *  - `/data/products.json`：版本清单（顶层数组，Well 一项带 `key: "well"`、`latest_version`、
 *    可选 `latest_code` / `latest_size` / `latest_date`，以及下载地址 `download_url`）；
 *  - `/well.html`：版本详情页（「看这一版改了什么」跳这里）；
 *  - 问题反馈页**不强制**在同一站点：反馈页地址是服务器面板里单独选填的一项（完整网页地址），
 *    留空时「我的」页不显示「问题反馈」入口。
 */
const val UPDATE_PRODUCTS_PATH = "/data/products.json"

/** Well 的详情页：安装包里「看这一版改了什么」跳这里。 */
const val UPDATE_DETAIL_PATH = "/well.html"

/**
 * 冷启动该不该自动查一次。纯函数，单测直接跑（真机上没法把时钟拨来拨去地验）。
 *
 * 两条规矩（每次打开 App 都查一次，不再有 6 小时节流）：
 * - 没有配置更新站点 → 不查，一个请求都不发；
 * - 用户把「自动检查更新」关了 → 不查。
 * 自动查的失败与「已最新」依然静默，只有「有新版本」才弹窗。
 */
fun shouldAutoCheck(autoOn: Boolean, hasBase: Boolean): Boolean =
    hasBase && autoOn

/**
 * 实际生效的更新 / 反馈站点地址：用户填了什么就是什么（去掉首尾空格）。
 *
 * 和 `serverBase` 不同：更新站点**没有内置兜底**，空串就是「未配置」——
 * 检查更新、版本详情、问题反馈都直接提示用户去服务器面板里填自己搭建的地址，不发请求。
 * 纯函数，单测直接跑；`AppData.updateBase` 存的是「用户填过的原文」，这一层只做 trim。
 */
fun resolveUpdateBase(raw: String): String = raw.trim()

/**
 * 相对路径转绝对地址。
 *
 * 三种入参都要能处理：站点给的 `download/Well-v1.0.apk`（相对）、`/data/products.json`
 * （根相对）、以及完整 URL。站点地址为空或路径为空时返回空串（未配置就不拼地址）。
 *
 * [base] 是用户配置的更新站点（见 [resolveUpdateBase]），没有默认值——
 * 所有调用点都必须显式传入，避免任何一处悄悄回落到某个固定站点。
 */
fun updateUrl(path: String, base: String): String {
    val raw = path.trim()
    val root = base.trim().trimEnd('/')
    if (raw.isEmpty() || root.isEmpty()) return ""
    return when {
        raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> raw
        raw.startsWith("/") -> root + raw
        else -> root + "/" + raw
    }
}

/**
 * 实际生效的反馈页地址：用户填了什么就是什么（去掉首尾空格）。
 * 空串 = 未配置：**不显示「我的 → 问题反馈」入口**（问题反馈是可选功能）。
 */
fun resolveFeedbackUrl(raw: String): String = raw.trim()

/**
 * 问题反馈页的完整地址。带两条参数：版本号与系统。
 *
 * 反馈页地址由使用者在服务器面板里单独选填（完整网页地址，不是站点前缀）；
 * 自建的反馈页可据此在顶部显示「程序版本 · 系统」，也方便按版本归档反馈。
 * 没填（空白）时返回**空串**：界面据此不显示问题反馈入口。
 *
 * 参数只留字母数字和 `. - _`：版本名和系统名本来就只有这些字符，
 * 万一以后有人往里面塞 `&` 或空格，也不会把地址拼坏或带进别的参数。
 */
fun feedbackUrl(page: String, versionName: String, os: String = "Android"): String {
    val abs = page.trim()
    if (abs.isEmpty()) return ""
    val extra = listOf("ver" to versionName, "os" to os)
        .map { (k, v) ->
            k to v.trim().filter { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' || it == '.' || it == '-' || it == '_' }
        }
        .filter { it.second.isNotBlank() }
        .joinToString("&") { (k, v) -> "$k=$v" }
    if (extra.isEmpty()) return abs
    return abs + (if (abs.contains('?')) "&" else "?") + extra
}

/**
 * 站点清单里 Well 那一行，只留判断更新要用的字段。
 *
 * [versionCode] = 0 表示站点没给 `latest_code`（清单里可以没有这个字段），
 * 这时候只靠 [versionName] 逐段比数字。
 */
data class UpdateInfo(
    val versionName: String,
    val versionCode: Int = 0,
    val sizeBytes: Long = 0L,
    val dateText: String = "",
    /** 已经转成绝对地址，直接可以下载。 */
    val downloadUrl: String,
)

/** 一次检查的结果。[Failed.message] 是能直接显示给用户的人话。 */
sealed interface UpdateResult {
    data class Newer(val info: UpdateInfo) : UpdateResult
    data class Latest(val versionName: String) : UpdateResult
    data class Failed(val message: String) : UpdateResult
}

/** 清单解析的中间形态：把 `org.json` 挡在判定逻辑外面（JVM 单测里 `org.json` 是空壳）。 */
data class SiteProduct(
    val key: String,
    val versionName: String,
    val versionCode: Int,
    val sizeBytes: Long,
    val dateText: String,
    val downloadUrl: String,
)

/**
 * 清单里给的下载地址能不能用。
 *
 * 三条都必须满足：
 * 1. **https** —— 这一条**永不放松**，见下面的警告；
 * 2. 主机名与传入的 [base]（用户配置的更新站点）**相同**；
 * 3. 地址能被 `URL()` 解析。
 *
 * 不加这条，站点一旦被改（或被劫持）给出 `http://别的域名/x.apk`，
 * App 就会照单全收地下载并递给系统安装器——「检查更新」等于变成任意 APK 的入口。
 *
 * ⚠️ **禁止**为了「更新地址可配置」就把 https 判断删掉、或改成 `startsWith("http")`：
 * 那等于允许用明文 http 下发安装包，中间人换一个包就能静默升级成别人的 App。
 * 配置的站点是 http 时，这里一律返回 false（检查更新会明确报「不是 https」），
 * 界面那边也会提示用户换成 https —— 内网自建的 http 更新源可以用浏览器手动装，
 * 但不能走 App 这条自动下载 + 安装的链路。
 */
fun downloadUrlAllowed(url: String, base: String): Boolean = runCatching {
    val u = URL(url.trim())
    val site = URL(base.trim())
    // 配置的站点本身也要是 https：http 站点只能查版本，不能走自动下载安装
    site.protocol.equals("https", ignoreCase = true) &&
        u.protocol.equals("https", ignoreCase = true) &&
        u.host.equals(site.host, ignoreCase = true)
}.getOrDefault(false)

/**
 * 读「还没安装的 APK 文件」的签名时要带的旗标。
 *
 * 系统坑：Android 9 / 10（API 28、29）的 `getPackageArchiveInfo` 只在旗标里带了
 * 已废弃的 `GET_SIGNATURES`（0x40）时才会去校验并收集安装包证书；只传新旗标
 * `GET_SIGNING_CERTIFICATES`（0x08000000）时 `PackageInfo.signingInfo` 恒为 null
 * （Android 13 部分机型也有同样的回退）。于是正版包会被读成「没有签名」，
 * 再被当成「签名不是同一个」拒绝安装——在 Android 10 手机上出现的误报就是这个。
 * 所以 API 28+ 两个旗标一起带；已安装应用的 `getPackageInfo` 不受这个坑影响，仍只用新旗标。
 * 纯函数，单测直接跑（不引用 android 包，避免 JVM 单测里碰到空壳常量）。
 */
internal fun archiveInfoFlags(sdkInt: Int): Int =
    if (sdkInt >= 28) FLAG_GET_SIGNING_CERTIFICATES or FLAG_GET_SIGNATURES else FLAG_GET_SIGNATURES

/** 与 `PackageManager.GET_SIGNATURES` 同值（API 28 起废弃，Android 9/10 的档案校验只认它）。 */
private const val FLAG_GET_SIGNATURES = 0x00000040

/** 与 `PackageManager.GET_SIGNING_CERTIFICATES` 同值（API 28+）。 */
private const val FLAG_GET_SIGNING_CERTIFICATES = 0x08000000

/**
 * 安装包落在缓存目录里的文件名。
 *
 * [versionName] 来自站点的 JSON，**必须过滤**：不过滤的话，站上写一个
 * `../../databases/well.xml` 就能让下载写到应用私有目录之外
 * （「服务端 / 站点给的字符串直接当路径用」本身就不该存在）。纯函数，单测直接跑。
 */
fun apkFileName(versionName: String): String {
    val safe = versionName.trim()
        .filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }
        .trim('.')
        .take(32)
    if (safe.isBlank()) return "Well-vnew.apk"
    // Well-1.0 起版本名本身可能就带「Well-」前缀：不再叠成 Well-vWell-1.0.apk，
    // 并统一成规范写法 Well-<版本>（小写 well- 也收成 Well-）
    if (safe.startsWith("Well-", ignoreCase = true)) return "Well-" + safe.drop(5) + ".apk"
    return "Well-v" + safe + ".apk"
}

/**
 * 判「站点那版比本机新不新」。纯函数，单测直接跑。
 *
 * 口径分两层：
 * 1. **版本名是主口径**。清单里 `latest_version` 是必填的，
 *    `latest_code` 可以没有。名字逐段比数字已经能正确处理 `1.2.10 > 1.2.9`。
 * 2. **字面相同一律「已最新」**，哪怕 `latest_code` 更大：站点把数字忘了跟着升时，
 *    不能让所有人天天看到「有新版本」却下载到同一个包——那比漏一次更新更烦人。
 * 3. 只有名字**排位相同但字面不同**（`1.0` vs `1.0.0`）时，才用 `latest_code` 分高低。
 */
internal fun decide(
    entry: SiteProduct?,
    currentName: String,
    currentCode: Int,
    base: String,
): UpdateResult {
    if (entry == null) return UpdateResult.Failed("更新站点的版本清单里没找到 Well 这一项")

    val site = entry.versionName.trim()
    if (site.isEmpty()) return UpdateResult.Failed("版本清单里没写版本号")

    val download = entry.downloadUrl.trim()
    if (download.isEmpty()) return UpdateResult.Failed("版本清单里没给下载地址")

    // 地址必须是「配置的那个站点」的 https 地址。这里就拦掉，而不是等下载完再怀疑（https 这一条不放松）
    val absDownload = updateUrl(download, base)
    if (!downloadUrlAllowed(absDownload, base)) {
        return UpdateResult.Failed("版本清单给的下载地址不是这个更新站点的 https 地址，这一版不敢装")
    }

    val info = UpdateInfo(
        versionName = site,
        versionCode = entry.versionCode,
        sizeBytes = entry.sizeBytes,
        dateText = entry.dateText.trim(),
        downloadUrl = absDownload,
    )

    if (site == currentName.trim()) return UpdateResult.Latest(site)

    val cmp = compareNames(site, currentName)
    if (cmp > 0) return UpdateResult.Newer(info)
    if (cmp < 0) return UpdateResult.Latest(site)

    // 名字排位相同、字面不同（"1.0" vs "1.0.0"）：这时候才轮到数字版本号说话
    val byCode = entry.versionCode > 0 && currentCode > 0 && entry.versionCode > currentCode
    return if (byCode) UpdateResult.Newer(info) else UpdateResult.Latest(site)
}

/** 版本号里的一段：数字部分 + 有没有非数字尾巴（`7-beta2` 的尾巴是 `-beta2`）。 */
private data class Seg(val num: Int, val pre: Boolean)

private fun segments(name: String): List<Seg> {
    var cleaned = name.trim()
    // Well-1.0 起版本名带程序名：先去掉「Well-」前缀，再按段比数字
    if (cleaned.startsWith("Well-", ignoreCase = true)) cleaned = cleaned.drop(5)
    if (cleaned.startsWith("v") || cleaned.startsWith("V")) cleaned = cleaned.drop(1)
    if (cleaned.isEmpty()) return listOf(Seg(0, false))
    return cleaned.split('.').map { raw ->
        val digits = raw.takeWhile { it.isDigit() }
        Seg(digits.toIntOrNull() ?: 0, raw.length > digits.length)
    }
}

/**
 * 按 `.` 逐段比数字：`1.2.10` > `1.2.9`、`1.0` > `0.99`、缺的段当 0。
 *
 * 带非数字后缀的段算**预发布**，比同数字的正式版低（`1.2.7-beta2` < `1.2.7`）。
 * 纯函数，单测直接跑。
 */
internal fun compareNames(a: String, b: String): Int {
    val x = segments(a)
    val y = segments(b)
    val n = maxOf(x.size, y.size)
    for (i in 0 until n) {
        val p = x.getOrNull(i) ?: Seg(0, false)
        val q = y.getOrNull(i) ?: Seg(0, false)
        if (p.num != q.num) return if (p.num > q.num) 1 else -1
        if (p.pre != q.pre) return if (p.pre) -1 else 1
    }
    return 0
}

/** 站点清单里键在、值是 null 时 `optString` 会给出字符串 `"null"`，先判 `isNull`。 */
private fun str(o: JSONObject, key: String): String =
    if (o.isNull(key)) "" else o.optString(key, "")

/**
 * 从清单里挑出 Well 那一行；没有就返回 null（由 [decide] 翻成「没找到这个作品」）。
 *
 * 这一层是 `org.json` 的薄适配，**不进单测**：JVM 单测里 `org.json` 是空壳，
 * 能测的部分全在 [decide] / [compareNames] / [updateUrl] 里。
 */
internal fun parseProductsJson(text: String): SiteProduct? {
    val arr = JSONArray(text)
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val key = str(o, "key").trim()
        if (!key.equals("well", ignoreCase = true)) continue
        return SiteProduct(
            key = key,
            versionName = str(o, "latest_version"),
            versionCode = if (o.isNull("latest_code")) 0 else o.optInt("latest_code", 0),
            sizeBytes = if (o.isNull("latest_size")) 0L else o.optLong("latest_size", 0L),
            dateText = str(o, "latest_date"),
            downloadUrl = str(o, "download_url"),
        )
    }
    return null
}

/** 站点那一头的所有失败都收敛成这一条，[message] 直接给人看。 */
private class SiteError(override val message: String) : Exception(message)

private fun friendlySite(e: Exception): String = when (e) {
    is SocketTimeoutException -> "连不上更新站点，可能是这会儿没网"
    is ConnectException -> "连不上更新站点，可能是这会儿没网"
    is UnknownHostException -> "连不上更新站点，可能是这会儿没网"
    else -> e.message?.takeIf { it.isNotBlank() }?.let { "连不上更新站点：$it" }
        ?: "连不上更新站点，可能是这会儿没网"
}

/**
 * 查一次有没有新版本。
 *
 * 纯 IO，**必须在 IO 线程调用**（内部已 `withContext(Dispatchers.IO)`，协程调用方直接 await 即可）。
 * 站点地址为空时一个请求都不发，直接返回「还没配置更新站点」。
 */
object UpdateChecker {

    suspend fun check(base: String): UpdateResult = withContext(Dispatchers.IO) {
        if (base.isBlank()) {
            return@withContext UpdateResult.Failed(
                "还没配置更新站点：长按「我的 → 版本」打开服务器面板，在「更新站点地址」里填上你自己搭建的站点",
            )
        }

        val text = try {
            get(updateUrl(UPDATE_PRODUCTS_PATH, base))
        } catch (e: SiteError) {
            return@withContext UpdateResult.Failed(e.message)
        } catch (e: Exception) {
            return@withContext UpdateResult.Failed(friendlySite(e))
        }

        val entry = try {
            parseProductsJson(text)
        } catch (e: Exception) {
            return@withContext UpdateResult.Failed("版本清单看不懂（站点格式可能变了）")
        }

        decide(entry, APP_VERSION, APP_VERSION_CODE, base)
    }

    /** 取清单正文。状态码分档翻人话。 */
    private fun get(url: String): String {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 12_000
                useCaches = false
                setRequestProperty("User-Agent", "$APP_VERSION (android)")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
            }
            val status = conn.responseCode
            if (status == 403) throw SiteError("更新站点拒绝了这次请求（HTTP 403），检查一下站点配置")
            if (status == 404) throw SiteError("更新站点上没找到版本清单")
            if (status in 500..599) throw SiteError("更新站点出错了（HTTP $status），过一会儿再试")
            if (status !in 200..299) throw SiteError("更新站点回了个看不懂的回应（HTTP $status）")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn?.disconnect()
        }
    }
}

/**
 * 下载安装包。[download] 返回空串表示成功，否则是可以直接显示的人话。
 *
 * 必须按 `Content-Length` 校验落盘字节数：安装包有 9 MB 左右，
 * 中途断流时 HttpURLConnection 不会抛异常，只是提前 EOF —— 不校验的话，
 * 交给系统安装器的是一个半截包，用户看到的是「解析安装包失败」，完全不知道是没下完。
 */
object UpdateDownloader {

    suspend fun download(url: String, dest: File, onProgress: (Int) -> Unit): String =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                dest.parentFile?.mkdirs()
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 20_000
                    useCaches = false
                    setRequestProperty("User-Agent", "$APP_VERSION (android)")
                }
                val status = conn.responseCode
                if (status !in 200..299) return@withContext "下载没成功（HTTP $status），过一会儿再试"

                val total = conn.contentLengthLong
                var written = 0L
                val buf = ByteArray(64 * 1024)
                FileOutputStream(dest).use { out ->
                    conn.inputStream.use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            written += n
                            if (total > 0) {
                                onProgress(((written * 100) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                    out.flush()
                }
                if (total > 0 && written != total) {
                    dest.delete()
                    return@withContext "安装包没下载完整（$written/$total 字节），再来一次"
                }
                onProgress(100)
                ""
            } catch (e: Exception) {
                dest.delete()
                friendlySite(e)
            } finally {
                conn?.disconnect()
            }
        }
}

/**
 * 字节数翻成「8.6 MB」这种给人看的大小。纯函数。
 *
 * 用 `Locale.US` 固定小数点：某些系统语言下 `%.1f` 会给逗号（`8,6 MB`）。
 */
fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "大小未知"
    if (bytes < 1024L * 1024L) {
        val kb = (bytes / 1024.0).roundToInt().coerceAtLeast(1)
        return "$kb KB"
    }
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}
