package com.ruomu.well.ui.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * 复制身份码，并**标记成敏感内容**。
 *
 * 为什么：Android 13 起复制内容会在屏幕左下角弹一个预览浮层，输入法也会记住剪贴板历史。
 * 身份码是登录凭据的一半，明晃晃摆在那儿就等于半张钥匙被人看见。
 * 标记之后系统会把预览打码、不写进输入法历史。
 *
 * [ClipDescription.EXTRA_IS_SENSITIVE] 是 API 33 才有的常量，这里直接写字面值，
 * 免得低版本编译期就要做版本判断。
 */
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

/**
 * 复制到剪贴板，并标成「敏感内容」（Android 13+ 的剪贴板预览会遮住它）。
 *
 * [label] 只是给系统剪贴板管理界面看的标签。以前写死「身份码」，反馈内容复制出去
 * 也顶着这个标签，用户看剪贴板历史会误以为复制的是身份码。
 */
fun copySensitive(context: Context, text: String, label: String = "身份码") {
    if (text.isBlank()) return
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= 33) {
        runCatching {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(EXTRA_IS_SENSITIVE, true)
            }
        }
    }
    runCatching { cm.setPrimaryClip(clip) }
}
