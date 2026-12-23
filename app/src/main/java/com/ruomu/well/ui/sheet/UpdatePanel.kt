package com.ruomu.well.ui.sheet

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ruomu.well.data.APP_VERSION
import com.ruomu.well.data.UPDATE_DETAIL_PATH
import com.ruomu.well.data.UpdateChecker
import com.ruomu.well.data.UpdateDownloader
import com.ruomu.well.data.UpdateInfo
import com.ruomu.well.data.UpdateResult
import com.ruomu.well.data.WellStore
import com.ruomu.well.data.apkFileName
import com.ruomu.well.data.archiveInfoFlags
import com.ruomu.well.data.feedbackUrl
import com.ruomu.well.data.formatSize
import com.ruomu.well.data.shouldAutoCheck
import com.ruomu.well.data.updateUrl
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Muted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest

/**
 * 「检查更新」的界面状态。放在一个单例里而不是 ViewModel：
 * 弹窗要同时挂在主界面（[com.ruomu.well.ui.WellApp]）、入口在「我的」页，
 * 两处隔得远，走一个共享状态比往 ViewModel 里塞一堆临时字段更省事，也不会被切账号清掉。
 */
class UpdateUi {
    /** 弹窗显不显示。启动时自动查到的结果只在「有新版本」时打开它。 */
    var show by mutableStateOf(false)

    /** 正在查清单。 */
    var checking by mutableStateOf(false)

    /** 查到的新版本；null = 没有（或还没查）。 */
    var info by mutableStateOf<UpdateInfo?>(null)

    /** 已最新时站点报的版本号，用来在弹窗里回一句「更新站点上也是 1.0」。 */
    var latestName by mutableStateOf("")

    /** 手动查失败的原因。自动查失败**不往这里写**（启动时不打扰人）。 */
    var error by mutableStateOf("")

    var downloading by mutableStateOf(false)
    var progress by mutableStateOf(0)
    var installError by mutableStateOf("")

    /** 系统还没允许「安装未知应用」，要先引导去设置页。 */
    var needsPermission by mutableStateOf(false)

    /** 安装包已经交给系统安装器了（弹窗改成一句话，避免重复点下载）。 */
    var handedOff by mutableStateOf(false)
}

/**
 * 检查更新的编排：什么时候查、查完怎么显示、下载完怎么交给系统安装器。
 *
 * 三条硬规矩（都是产品上定死的）：
 * 1. **只在冷启动查一次**（每次重新打开 App 都查，不再有 6 小时节流）；
 *    退到后台再回来不重查。
 * 2. 自动查的失败与「已最新」**一律静默**，只有手动点「检查更新」才解释原因。
 * 3. 下载完**直接调系统安装器**，不自己装——安装确认必须由用户在系统界面点。
 */
object UpdateCenter {

    val ui = UpdateUi()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * 最近一次检查用的站点。
     *
     * 存一下是为了「详情页」那个按钮：它在更新弹窗里，拿不到 ViewModel，
     * 而它要打开的页面必须和这次检查是同一个站点。默认空串 = 还没查过。
     */
    private var lastBase: String = ""

    /**
     * 冷启动自动查一次（每次打开 App 都查一次，去掉 6 小时节流）。
     *
     * 该不该查由 [shouldAutoCheck] 判（纯函数、有单测）：没配置更新站点（源码编译出来的包
     * 没有任何内置地址，默认就是这种情况）、用户关了开关，这两种情况直接返回，一个请求都不发。
     */
    fun autoCheck(context: Context, base: String = "") {
        val app = context.applicationContext
        val should = shouldAutoCheck(
            autoOn = WellStore.autoUpdate(app),
            hasBase = base.isNotBlank(),
        )
        if (!should) return
        lastBase = base

        scope.launch {
            when (val r = UpdateChecker.check(base)) {
                is UpdateResult.Newer -> {
                    ui.info = r.info
                    ui.show = true
                }
                // 失败和「已最新」都不打扰人：启动时弹一句「没查到」纯属添堵
                else -> Unit
            }
        }
    }

    /** 手动点「检查更新」：一定要给出结论，包括失败原因。[base] 是用户配置的更新站点。 */
    fun check(context: Context, base: String = "") {
        if (ui.checking || ui.downloading) return
        lastBase = base

        ui.checking = true
        ui.show = true
        ui.info = null
        ui.latestName = ""
        ui.error = ""
        ui.installError = ""
        ui.needsPermission = false
        ui.handedOff = false

        scope.launch {
            val r = UpdateChecker.check(base)
            ui.checking = false
            when (r) {
                is UpdateResult.Newer -> ui.info = r.info
                is UpdateResult.Latest -> ui.latestName = r.versionName
                is UpdateResult.Failed -> ui.error = r.message
            }
        }
    }

    /** 下载并交给系统安装器。 */
    fun install(context: Context) {
        val info = ui.info ?: return
        val app = context.applicationContext
        if (ui.downloading || ui.handedOff) return

        // 安卓 8 起装非商店包要用户先允许「安装未知应用」。不先问这一句，
        // 点下去只会静默失败，用户以为按钮坏了。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !app.packageManager.canRequestPackageInstalls()
        ) {
            ui.needsPermission = true
            return
        }

        ui.downloading = true
        ui.installError = ""
        ui.progress = 0

        scope.launch {
            val dest = File(File(app.cacheDir, "updates"), apkFileName(info.versionName))
            val err = UpdateDownloader.download(info.downloadUrl, dest) { p -> ui.progress = p }
            ui.downloading = false
            if (err.isNotBlank()) {
                ui.installError = err
                return@launch
            }
            // 装之前先认一下这个包：不是 Well、或者不是同一个签名，一律不往下递
            val bad = verifyApk(app, dest)
            if (bad.isNotBlank()) {
                dest.delete()
                ui.installError = bad
                return@launch
            }
            handOff(app, dest)
        }
    }

    /**
     * 确认下载到的文件真的是「我们自己签的 Well」，不是随便一个 apk。
     *
     * 光比对包名不够：别人可以做一个包名相同、签名不同的包。比对签名才挡得住
     * 「下载被换成一个改过的包」——尤其是这条链路最后一步是交给系统安装器，
     * 用户看到系统界面时很容易直接点「安装」。返回空串表示通过。
     */
    private fun verifyApk(app: Context, file: File): String {
        val pm = app.packageManager
        // Android 9（API 28）起 `signatures` 已废弃，改读 `signingInfo`
        // （GET_SIGNING_CERTIFICATES）；老字段在新系统上可能拿到空数组或旧证书，会导致验签误报。
        // 只有「读还没安装的 APK 文件」这一路在 Android 9/10 上必须并上旧旗标
        // GET_SIGNATURES，否则系统不收集证书、signingInfo 恒为 null（详见 archiveInfoFlags）；
        // 已安装应用那一路不受影响，仍只用新旗标。
        val archive = pm.getPackageArchiveInfo(file.absolutePath, archiveInfoFlags(Build.VERSION.SDK_INT))
            ?: return "下载到的文件不是安装包，删掉重下一次"
        val ownFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        if (archive.packageName != app.packageName) {
            return "下载到的不是 Well 的安装包，没有装"
        }
        val mine = signingDigests(archive)
        val theirs = signingDigests(pm.getPackageInfo(app.packageName, ownFlags))
        if (mine.isEmpty() || theirs.isEmpty() || mine != theirs) {
            return "安装包的签名和这台手机上的 Well 不是同一个，不敢装（下载内容可能被换过）"
        }
        return ""
    }

    /**
     * 取出一个包的签名证书指纹集合（SHA-256 十六进制）。
     * API 28+ 读 [android.content.pm.SigningInfo.getApkContentsSigners]（真正给这个包签名的证书），
     * 更早的系统退回已废弃的 `signatures`。按集合比，多个签名者的先后顺序不影响结果。
     * API 28+ 上 signingInfo 取不到时也退回 `signatures`——个别系统/机型两个
     * 字段只填其中一个，只要拿到证书就能比，不该因为字段为空直接判「签名不同」。
     */
    private fun signingDigests(info: PackageInfo): Set<String> {
        val sigs: List<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.toList().orEmpty().ifEmpty { legacySignatures(info) }
        } else {
            legacySignatures(info)
        }
        return sigs.mapNotNull { sig ->
            runCatching {
                MessageDigest.getInstance("SHA-256")
                    .digest(sig.toByteArray())
                    .joinToString("") { b -> "%02x".format(b) }
            }.getOrNull()
        }.toSet()
    }

    /** 旧字段 `signatures`（API 28 起废弃，只在上面两处兜底用）。 */
    @Suppress("DEPRECATION")
    private fun legacySignatures(info: PackageInfo): List<Signature> = info.signatures?.toList().orEmpty()

    /** 去系统的「安装未知应用」设置页。回来再点一次下载即可。 */
    fun openInstallSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + context.packageName),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        // 关掉这一页，回到更新弹窗；用户允许之后再点「下载并安装」就会真的往下走
        ui.needsPermission = false
    }

    /** 「以后再说」：只关面板，保留 [UpdateUi.info]，这样「我的」页还能提示有新版。 */
    fun dismiss() {
        ui.show = false
        ui.needsPermission = false
        ui.installError = ""
    }

    /** 打开「这一版改了什么」详情页（用最近一次检查的那个站点）。 */
    fun openDetail(context: Context) {
        val url = updateUrl(UPDATE_DETAIL_PATH, lastBase)
        if (url.isBlank()) return
        openInBrowser(context, url)
    }

    /**
     * 「问题反馈」直接打开用户填的反馈页（App 内不再自己收；Well-1.0 起反馈页地址单独选填）。
     *
     * 带上版本和系统：页面顶部可显示「程序版本 · Android」，方便对照问题。
     * 没填反馈页地址时「我的」页本来就不显示这个入口；真打不开（比如没装浏览器）返回 false。
     */
    fun openFeedback(context: Context, page: String, versionName: String = APP_VERSION): Boolean {
        val url = feedbackUrl(page, versionName)
        if (url.isBlank()) return false
        return openInBrowser(context, url)
    }

    private fun openInBrowser(context: Context, url: String): Boolean = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    /**
     * 把下载好的安装包交给系统安装器。
     *
     * 用 FileProvider 给一个临时可读的 content:// URI：安卓 7 起直接传 `file://` 会
     * 抛 `FileUriExposedException`。`clipData` 也要设，部分国产 ROM 只认它给的授权。
     */
    private fun handOff(app: Context, file: File) {
        try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = ClipData.newRawUri("", uri)
            }
            app.startActivity(intent)
            ui.handedOff = true
        } catch (e: ActivityNotFoundException) {
            ui.installError = "这台手机没有能打开安装包的应用（可能被系统精简了）"
        } catch (e: Exception) {
            ui.installError = e.message?.takeIf { it.isNotBlank() } ?: "打不开系统安装器，换个方式装吧"
        }
    }
}

/**
 * 更新弹窗。挂在主界面里（不是「我的」页），这样启动时自动查到的结果也能弹出来。
 *
 * 五种形态：查清单中 / 有新版本（含下载中、已交给安装器）/ 已最新 / 没查到 / 没允许安装。
 */
@Composable
fun UpdateDialog() {
    val ui = UpdateCenter.ui
    val ctx = LocalContext.current
    if (!ui.show) return

    when {
        ui.needsPermission -> AlertDialog(
            onDismissRequest = { ui.needsPermission = false },
            title = { Text("系统还没允许 Well 安装应用") },
            text = {
                Text(
                    "在这一页把「允许来自此来源的应用」打开，然后回来再点一次下载。\n" +
                        "装的时候直接覆盖，任务、打卡、积分都留着。",
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = { UpdateCenter.openInstallSettings(ctx) }) {
                    Text("去设置", color = Brand)
                }
            },
            dismissButton = {
                TextButton(onClick = { ui.needsPermission = false }) {
                    Text("知道了", color = Muted)
                }
            },
        )

        ui.checking -> AlertDialog(
            onDismissRequest = { ui.show = false },
            title = { Text("检查更新") },
            text = { Text("正在向更新站点查询…", fontSize = 14.sp, color = Muted) },
            confirmButton = {
                TextButton(onClick = { ui.show = false }) { Text("知道了", color = Muted) }
            },
        )

        ui.info != null || ui.downloading || ui.installError.isNotBlank() -> {
            val info = ui.info
            AlertDialog(
                onDismissRequest = { if (!ui.downloading) UpdateCenter.dismiss() },
                title = { Text(if (info != null) "有新版本 ${info.versionName}" else "检查更新") },
                text = {
                    Column {
                        if (ui.downloading) {
                            Text(
                                "正在下载… ${ui.progress}%",
                                fontSize = 14.sp,
                                color = Muted,
                                lineHeight = 21.sp,
                            )
                            SpacerScreen()
                            Text(
                                "安装包大约 ${info?.let { formatSize(it.sizeBytes) } ?: "几兆"}，" +
                                    "下好之后会直接打开系统安装器。",
                                fontSize = 12.sp,
                                color = Faint,
                                lineHeight = 18.sp,
                            )
                        } else if (ui.handedOff) {
                            Text(
                                "已经交给系统安装器了，按提示装完就好。\n" +
                                    "装的时候直接覆盖，任务、打卡、积分都留着。",
                                fontSize = 14.sp,
                                color = Muted,
                                lineHeight = 21.sp,
                            )
                        } else if (info != null) {
                            Text(
                                "你现在是 $APP_VERSION，更新站点上是 ${info.versionName}" +
                                    "（${formatSize(info.sizeBytes)}" +
                                    (if (info.dateText.isNotBlank()) "，${info.dateText}" else "") + "）。",
                                fontSize = 14.sp,
                                color = Muted,
                                lineHeight = 21.sp,
                            )
                            SpacerScreen()
                            Text(
                                "装的时候直接覆盖，任务、打卡、积分都留着。\n" +
                                    "装之前建议先看一眼「消息」页顶部那行同步状态。",
                                fontSize = 14.sp,
                                color = Muted,
                                lineHeight = 21.sp,
                            )
                        }

                        if (ui.installError.isNotBlank()) {
                            SpacerScreen()
                            Text(
                                ui.installError,
                                fontSize = 13.sp,
                                color = Danger,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }

                        if (!ui.downloading && !ui.handedOff && info != null) {
                            Spacer(modifier = androidx.compose.ui.Modifier.height(2.dp))
                            TextButton(onClick = { UpdateCenter.openDetail(ctx) }) {
                                Text("看这一版改了什么 ›", fontSize = 13.sp, color = Brand)
                            }
                        }
                    }
                },
                confirmButton = {
                    if (ui.handedOff) {
                        TextButton(onClick = { UpdateCenter.dismiss() }) {
                            Text("知道了", color = Brand)
                        }
                    } else {
                        TextButton(
                            enabled = !ui.downloading,
                            onClick = { UpdateCenter.install(ctx) },
                        ) {
                            Text(
                                when {
                                    ui.downloading -> "正在下载…"
                                    ui.installError.isNotBlank() -> "再试一次"
                                    else -> "下载并安装"
                                },
                                color = if (ui.downloading) Faint else Brand,
                            )
                        }
                    }
                },
                dismissButton = {
                    if (!ui.downloading && !ui.handedOff) {
                        TextButton(onClick = { UpdateCenter.dismiss() }) {
                            Text("以后再说", color = Muted)
                        }
                    }
                },
            )
        }

        ui.error.isNotBlank() -> AlertDialog(
            onDismissRequest = { UpdateCenter.dismiss() },
            title = { Text("没查到") },
            text = {
                Text(
                    ui.error + "\n\n不影响你用：任务和打卡本来就不需要联网。",
                    fontSize = 14.sp,
                    color = Muted,
                    lineHeight = 21.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { UpdateCenter.dismiss() }) { Text("知道了", color = Brand) }
            },
        )

        ui.latestName.isNotBlank() -> AlertDialog(
            onDismissRequest = { UpdateCenter.dismiss() },
            title = { Text("已是最新") },
            text = {
                Text(
                    if (ui.latestName == APP_VERSION) {
                        "你现在是 $APP_VERSION，更新站点上也是 $APP_VERSION。"
                    } else {
                        "你现在是 $APP_VERSION，更新站点上是 ${ui.latestName}，不比你这台新。"
                    },
                    fontSize = 14.sp,
                    color = Muted,
                    lineHeight = 21.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { UpdateCenter.dismiss() }) { Text("知道了", color = Brand) }
            },
        )
    }
}

/** 弹窗正文里的小间隔。单独抽出来只是为了让上面几段的排版一致。 */
@Composable
private fun SpacerScreen() {
    Spacer(modifier = androidx.compose.ui.Modifier.height(8.dp))
}
