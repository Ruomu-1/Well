package com.ruomu.well.domain

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 日期纯函数。全部不碰存储、不碰 Android API，可以直接喂 JVM 单测。
 *
 * 刻意用 java.util.Calendar / SimpleDateFormat 而不是 java.time：
 * minSdk = 24，java.time 要 API 26 或开 core library desugaring（会引入额外依赖），
 * 而这里只需要本地时区的 yyyy-MM-dd / HH:mm 这几个动作，Calendar 够用且零依赖。
 *
 * 所有函数都接收可注入的 `Date`（默认当前时刻），这样单测可以固定时间点。
 */

const val DATE_YYYY_MM_DD = "yyyy-MM-dd"

private const val ONE_DAY_MS = 86_400_000.0

/** 每次新建实例：SimpleDateFormat 不是线程安全的，共享单例最容易在后台线程崩。 */
private fun dateFormat(): SimpleDateFormat =
    SimpleDateFormat(DATE_YYYY_MM_DD, Locale.US).apply { isLenient = false }

private fun hmFormat(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.US)

private val ISO_PATTERNS = listOf(
    "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    "yyyy-MM-dd'T'HH:mm:ss.SSS",
    "yyyy-MM-dd'T'HH:mm:ss",
)

private val WEEKDAY_CN = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

/** 本地日期 yyyy-MM-dd。注意：绝不能用 UTC，否则早上 8 点前会被算成前一天。 */
fun todayStr(d: Date = Date()): String = dateFormat().format(d)

/** 本地时分 HH:mm。 */
fun nowHM(d: Date = Date()): String = hmFormat().format(d)

/** 手机所在时区比 UTC 快多少分钟（北京 = 480）。服务器靠它算「你那边的今天和现在」。 */
fun tzMinutes(d: Date = Date()): Int = java.util.TimeZone.getDefault().getOffset(d.time) / 60_000

/** 当前时刻的 ISO 8601（带本地时区偏移，如 2026-12-03T00:12:34.567+08:00）。 */
fun isoNow(d: Date = Date()): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(d)

/** 解析 yyyy-MM-dd 为本地零点；解析失败返回 null。 */
fun parseDate(date: String?): Date? {
    if (date.isNullOrBlank()) return null
    return runCatching { dateFormat().parse(date) }.getOrNull()
}

/** 日期加减天数。解析失败就原样返回，不让坏数据把界面搞崩。 */
fun addDays(date: String, n: Int): String {
    val base = parseDate(date) ?: return date
    val c = Calendar.getInstance().apply {
        time = base
        add(Calendar.DAY_OF_MONTH, n)
    }
    return dateFormat().format(c.time)
}

/**
 * b − a 的天数（正数表示 b 在 a 之后）。
 * 用毫秒差再四舍五入，是因为夏令时那天只有 23 或 25 小时，直接除会得到 58 天。
 */
fun daysBetween(a: String, b: String): Int {
    val da = parseDate(a) ?: return 0
    val db = parseDate(b) ?: return 0
    return Math.round((db.time - da.time) / ONE_DAY_MS).toInt()
}

/** 0=周日..6=周六；解析失败返回 -1。 */
fun weekdayOf(date: String): Int {
    val d = parseDate(date) ?: return -1
    val c = Calendar.getInstance().apply { time = d }
    return c.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
}

/** weekdays 空 = 每天；否则看这天星期几在不在集合里。 */
fun isScheduledToday(weekdays: List<Int>, date: String): Boolean {
    if (weekdays.isEmpty()) return true
    val w = weekdayOf(date)
    return w >= 0 && weekdays.contains(w)
}

/** "HH:mm" → 当天第几分钟。容忍 "9:05" 这种没补零的写法。 */
fun hmToMinutes(hm: String): Int {
    val parts = hm.trim().split(":")
    val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
    val m = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
    return h * 60 + m
}

/** a 的时分是否严格晚于 b 的时分。按分钟比，避免字符串比较被 "9:05" 坑到。 */
fun isHmAfter(a: String, b: String): Boolean = hmToMinutes(a) > hmToMinutes(b)

/** 当前时刻是否已过截止时分（严格大于才算过）。 */
fun isPastDeadline(deadline: String, at: Date = Date()): Boolean =
    isHmAfter(nowHM(at), deadline)

/** ISO 时刻 → 它所在的本地日期 yyyy-MM-dd。 */
fun localDateOf(iso: String?): String {
    val d = parseIso(iso) ?: return ""
    return dateFormat().format(d)
}

/** ISO 时刻 → 本地时分 HH:mm。 */
fun hmOf(iso: String?): String {
    val d = parseIso(iso) ?: return ""
    return hmFormat().format(d)
}

/** 解析 ISO 8601；带时区偏移的优先按偏移解析，失败再退回「只有日期」。 */
fun parseIso(iso: String?): Date? {
    if (iso.isNullOrBlank()) return null
    for (pattern in ISO_PATTERNS) {
        val parsed = runCatching {
            SimpleDateFormat(pattern, Locale.US).parse(iso)
        }.getOrNull()
        if (parsed != null) return parsed
    }
    // 兜底：只认前 10 位的日期，当成本地零点（极端坏数据下宁可差一天也别崩）
    return parseDate(iso.take(10))
}

/** 12月3日 周三 */
fun prettyDate(date: String): String {
    val d = parseDate(date) ?: return date
    val c = Calendar.getInstance().apply { time = d }
    return "${c.get(Calendar.MONTH) + 1}月${c.get(Calendar.DAY_OF_MONTH)}日 " +
        WEEKDAY_CN[c.get(Calendar.DAY_OF_WEEK) - 1]
}

/** MM/dd，用于「不是今天」的打卡时间前缀。 */
fun shortDate(date: String): String {
    val d = parseDate(date) ?: return date
    val c = Calendar.getInstance().apply { time = d }
    return String.format(
        Locale.US,
        "%02d/%02d",
        c.get(Calendar.MONTH) + 1,
        c.get(Calendar.DAY_OF_MONTH),
    )
}

/** 问候语：<6 还没睡 / <11 早上好 / <14 中午好 / <18 下午好 / 其余 晚上好。 */
fun greeting(d: Date = Date()): String {
    val hour = Calendar.getInstance().apply { time = d }.get(Calendar.HOUR_OF_DAY)
    return when {
        hour < 6 -> "还没睡"
        hour < 11 -> "早上好"
        hour < 14 -> "中午好"
        hour < 18 -> "下午好"
        else -> "晚上好"
    }
}

/**
 * 日期选择器用的是「UTC 零点毫秒」。直接拿本地零点去喂会差一天，
 * 所以这里显式按 UTC 天构建 / 还原。
 */
fun dateToPickerMillis(date: String): Long {
    val local = Calendar.getInstance().apply { time = parseDate(date) ?: Date() }
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(
            local.get(Calendar.YEAR),
            local.get(Calendar.MONTH),
            local.get(Calendar.DAY_OF_MONTH),
        )
    }
    return utc.timeInMillis
}

/** 日期选择器返回值（UTC 零点毫秒）→ 本地日期 yyyy-MM-dd。 */
fun pickerMillisToDate(millis: Long): String {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
    val local = Calendar.getInstance().apply {
        clear()
        set(
            utc.get(Calendar.YEAR),
            utc.get(Calendar.MONTH),
            utc.get(Calendar.DAY_OF_MONTH),
        )
    }
    return dateFormat().format(local.time)
}
