package com.ruomu.well.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.ruomu.well.MainActivity
import com.ruomu.well.R

/**
 * 番茄钟走完一段时的「响一下」：一条通知 + 一次震动。
 *
 * 为什么放在数据层而不是服务里：到点可能由前台服务推进，也可能由界面的循环推进
 * （App 还活着的时候两边都在每秒检查）。只有**先发现到点的那一个**会调到这里，
 * 所以不会重复；放在推进函数旁边，才不会出现「服务发现已经有人推进过了，于是没响」。
 *
 * 通知渠道和前台服务共用 `pomo`：用户关掉这个渠道，倒计时和完成提醒一起关，符合直觉。
 */
object PomodoroNotify {

    private const val CHANNEL = "pomo"
    private const val NOTIF_DONE = 72

    /** 走完一段：发一条「完成」通知 + 震动。重复调用是同一条通知（同 id），不会堆。 */
    fun finished(context: Context, next: Pomo) {
        ensureChannel(context)
        val wasFocus = next.mode != "focus"
        val text = if (wasFocus) {
            "一个番茄完成，去休息 ${next.breakMin} 分钟"
        } else {
            "休息结束，回来继续"
        }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_pomo)
            .setContentTitle(if (wasFocus) "一个番茄完成" else "休息结束")
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openApp(context))
            .build()
        val mgr = context.getSystemService(NotificationManager::class.java)
        runCatching { mgr?.notify(NOTIF_DONE, n) }
        vibrate(context)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL, "番茄钟", NotificationManager.IMPORTANCE_LOW).apply {
                description = "计时中显示剩余时间；走完一段会提醒"
                setShowBadge(false)
            },
        )
    }

    private fun openApp(context: Context): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    @Suppress("DEPRECATION")
    private fun vibrate(context: Context) {
        val v = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        } ?: return
        if (!v.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                v.vibrate(500)
            }
        }
    }
}
