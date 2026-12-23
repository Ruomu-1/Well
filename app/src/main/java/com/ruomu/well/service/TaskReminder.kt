package com.ruomu.well.service

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ruomu.well.MainActivity
import com.ruomu.well.R
import com.ruomu.well.data.AppData
import com.ruomu.well.data.WellStore
import com.ruomu.well.domain.ReminderEvent
import com.ruomu.well.domain.dueRemindersNow
import com.ruomu.well.domain.effectiveSettleOf
import com.ruomu.well.domain.nextReminderTrigger
import com.ruomu.well.domain.reminderKeyDate
import com.ruomu.well.domain.reminderNotifyText
import com.ruomu.well.domain.reminderNotifyTitle
import com.ruomu.well.domain.todayStr
import java.util.Date

/**
 * 任务快结束前提醒的 Android 侧（2026-12-22）：闹钟 + 系统通知。
 *
 * 只有一个入口 [sync]：设置 / 数据一变、回到前台、闹钟到点、开机或系统时间变化时都调它。
 * 它做三件事：
 *  1. 取消旧闹钟（避免改设置 / 打卡后还留着上一份）；
 *  2. 把此刻已经进入提前窗口、还没发过的提醒立刻发掉（每条任务每天只发一次，记在去重键里）；
 *  3. 算出下一次触发时刻交给 AlarmManager。
 *
 * 说明：Android 12+ 没开「闹钟和提醒」特殊权限时退化成 `setAndAllowWhileIdle`（非精确），
 * 系统省电 / 待机下可能晚几分钟；真机重启、改时间后由 BootReceiver 重新排。
 */
object TaskReminder {

    private const val CHANNEL_ID = "task_remind"
    private const val CHANNEL_NAME = "任务截止提醒"
    private const val ACTION_TRIGGER = "com.ruomu.well.action.TASK_REMIND_TRIGGER"
    private const val REQ_ALARM = 9201

    /**
     * 重排闹钟并按需立即补发提醒。没开提醒 / 没有数据时只取消闹钟。
     *
     * [data] 传刚改完的内存数据（commit 里传，避免落盘队列还没写完读到旧数据）；
     * 不传时从本机读当前账号那份。
     */
    fun sync(context: Context, data: AppData? = null) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent(ctx)
        runCatching { am.cancel(pi) }
        if (!WellStore.taskRemindOn(ctx)) return
        val d = data ?: WellStore.load(ctx) ?: return
        val lead = WellStore.taskRemindMinutes(ctx)
        val nowMs = System.currentTimeMillis()
        val today = todayStr(Date(nowMs))
        val fired = WellStore.taskReminderFiredKeys(ctx)
            .filter { reminderKeyDate(it) >= today }
            .toHashSet()
        val settle = effectiveSettleOf(d)

        val due = dueRemindersNow(
            tasks = d.tasks,
            checkIns = d.checkIns,
            cycleHistory = d.cycleHistory,
            cycle = d.cycle,
            settle = settle,
            leadMinutes = lead,
            nowMs = nowMs,
            firedKeys = fired,
        )
        var changed = false
        for (e in due) {
            // 通知权限没给时不记为「已提醒」，等用户允许后回到 App 还能补发
            if (post(ctx, e, nowMs)) {
                fired.add(e.key)
                changed = true
            }
        }
        if (changed) {
            WellStore.setTaskReminderFiredKeys(
                ctx,
                fired.filter { reminderKeyDate(it) >= today }.toSet(),
            )
        }

        val next = nextReminderTrigger(
            tasks = d.tasks,
            checkIns = d.checkIns,
            cycleHistory = d.cycleHistory,
            cycle = d.cycle,
            settle = settle,
            leadMinutes = lead,
            nowMs = System.currentTimeMillis(),
            firedKeys = fired,
        ) ?: return
        scheduleAt(ctx, am, pi, next)
    }

    private fun alarmIntent(ctx: Context): PendingIntent {
        val i = Intent(ctx, TaskReminderReceiver::class.java).setAction(ACTION_TRIGGER)
        return PendingIntent.getBroadcast(
            ctx,
            REQ_ALARM,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun scheduleAt(ctx: Context, am: AlarmManager, pi: PendingIntent, atMs: Long) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            }
        }.onFailure {
            // 个别系统对精确闹钟更严：退回非精确，保证提醒还能到
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) }
        }
    }

    private fun post(ctx: Context, e: ReminderEvent, nowMs: Long): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        ensureChannel(ctx)
        // 每个任务每天一条通知：同一条任务改设置 / 重排不会堆出第二条
        val id = 10_000 + ((e.key.hashCode() and 0x7fffffff) % 1_000_000)
        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val open = PendingIntent.getActivity(
            ctx,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = reminderNotifyText(e, nowMs)
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pomo)
            .setContentTitle(reminderNotifyTitle())
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return runCatching {
            val mgr = ctx.getSystemService(NotificationManager::class.java) ?: return false
            mgr.notify(id, n)
            true
        }.getOrDefault(false)
    }

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val mgr = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                description = "任务快结束前提醒打卡"
                enableVibration(true)
            },
        )
    }
}

/** 闹钟到点：重新算一遍该发什么、下一次什么时候。 */
class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        TaskReminder.sync(context)
    }
}

/** 开机 / 更新安装 / 系统时间变化后重新排闹钟。 */
class TaskReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        TaskReminder.sync(context)
    }
}
