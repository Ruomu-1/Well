package com.ruomu.well.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ruomu.well.MainActivity
import com.ruomu.well.R
import com.ruomu.well.data.Pomo
import com.ruomu.well.data.PomodoroEngine
import com.ruomu.well.data.WellStore
import com.ruomu.well.domain.POMO_BREAK
import com.ruomu.well.domain.pomoClock
import com.ruomu.well.domain.pomoDoneToday
import com.ruomu.well.domain.pomoRemainingMs
import com.ruomu.well.domain.todayStr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 番茄钟的前台服务：**只在计时中活着**。
 *
 * 为什么非要前台服务：番茄钟的价值在「息屏也在走」。普通后台进程会被系统随时回收，
 * 到点了既不响也不记。前台服务带一条常驻通知，系统就不会杀它；通知里用系统自己的
 * 倒计时（chronometer）显示剩余，不用每秒改一次通知。
 *
 * 谁推进状态：只有这里（以及 ViewModel 的备用循环）调 [PomodoroEngine.advance]，
 * 它读盘、到点才写盘，且幂等——两边同时调也只会记一个番茄。
 *
 * 到点之后：震动 + 一条「完成」通知，然后自己停掉（不再常驻）。
 * 不做精确闹钟：那要单独申请「闹钟和提醒」权限，收益只有几十毫秒，不值得。
 */
class PomodoroService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val now = System.currentTimeMillis()
        val p = WellStore.loadPomo(this)
        // 必须先 startForeground 再判断：Android 12 起「起了前台服务却没在 5 秒内挂通知」会崩
        startForegroundCompat(buildNotification(p, now))
        if (!p.running) {
            stopSelf()
            return START_NOT_STICKY
        }
        loopJob?.cancel()
        loopJob = scope.launch {
            while (isActive) {
                delay(1000)
                val (next, finished) = PomodoroEngine.advance(this@PomodoroService)
                // 「完成通知 + 震动」已经由推进函数发过了（界面那边可能先发现），
                // 这里只负责把常驻倒计时撤掉、自己退出。
                if (finished) {
                    ServiceCompat.stopForeground(this@PomodoroService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }
                if (!next.running) {
                    stopSelf()
                    break
                }
            }
        }
        // 被系统杀掉后重启：intent 是 null，也要接着读盘把计时接上
        return START_STICKY
    }

    override fun onDestroy() {
        loopJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- 通知

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL, "番茄钟", NotificationManager.IMPORTANCE_LOW).apply {
                description = "计时中显示剩余时间；走完一段会提醒"
                setShowBadge(false)
            },
        )
    }

    private fun startForegroundCompat(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= 34) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ONGOING, n, type)
    }

    private fun buildNotification(p: Pomo, now: Long): Notification {
        val remain = pomoRemainingMs(p, now)
        val isBreak = p.mode == POMO_BREAK
        val title = when {
            !p.running -> "番茄钟已暂停"
            isBreak -> "休息中"
            else -> "专注中"
        }
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_pomo)
            .setContentTitle(title)
            .setContentText("今天 ${pomoDoneToday(p, todayStr())} 个番茄 · 点开看看")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent())
        if (p.running) {
            builder.setUsesChronometer(true)
            builder.setChronometerCountDown(true)
            builder.setWhen(System.currentTimeMillis() + remain)
        } else {
            builder.setContentText("还剩 ${pomoClock(remain)} · 点开继续")
        }
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent {
        val i = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val CHANNEL = "pomo"
        private const val NOTIF_ONGOING = 71
        private const val NOTIF_DONE = 72

        /** 起服务。系统不让起（后台限制）时静默失败——界面自己的循环仍会补记完成。 */
        fun start(context: Context) {
            val i = Intent(context, PomodoroService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) {
                    ContextCompat.startForegroundService(context, i)
                } else {
                    context.startService(i)
                }
            }
        }

        /** 启动时接上上次没走完的计时，同上，失败不抛。 */
        fun startQuietly(context: Context) = start(context)

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, PomodoroService::class.java)) }
        }
    }
}
