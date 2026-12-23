package com.ruomu.well.domain

import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.PointMiss
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 测试公共夹具。
 *
 * 关键约定：所有测试类在 @Before 里把默认时区固定成 [TEST_TZ]，
 * 否则 localDateOf / todayStr / nowHM 的行为会随构建机时区漂移。
 */

internal const val TEST_TZ = "Asia/Shanghai"

/** 默认结算时间，跟 DEFAULT_SETTLE 同值，但这里独立写死，避免「用被测常量测被测代码」。 */
internal const val SETTLE = "23:00"

/**
 * 造一个本地时刻。
 * 刻意用独立的 SimpleDateFormat 并显式指定时区，不依赖被测的 parseDate。
 */
internal fun localAt(date: String, hm: String): Date {
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone(TEST_TZ)
    }
    return requireNotNull(fmt.parse("$date $hm")) { "夹具日期无法解析：$date $hm" }
}

/** 造一条 ISO 8601 字符串，格式与 isoNow() 的产出一致（带 +08:00 偏移）。 */
internal fun isoAt(date: String, hm: String): String = "${date}T$hm:00.000+08:00"

internal fun dailyTask(
    id: String = "d1",
    weekdays: List<Int> = emptyList(),
    deadline: String? = null,
    archived: Boolean = false,
    endedAt: String? = null,
    createdAt: String = isoAt("2026-12-01", "09:00"),
): Task = Task(
    id = id,
    title = "跑步 30 分钟",
    kind = TaskKind.DAILY,
    color = "#4f46e5",
    weekdays = weekdays,
    deadline = deadline,
    dueDate = null,
    archived = archived,
    endedAt = endedAt,
    createdAt = createdAt,
)

internal fun todoTask(
    id: String = "t1",
    dueDate: String? = "2026-12-02",
    archived: Boolean = false,
    endedAt: String? = null,
    createdAt: String = isoAt("2026-12-01", "09:00"),
): Task = Task(
    id = id,
    title = "交周报",
    kind = TaskKind.TODO,
    color = "#0ea5e9",
    weekdays = emptyList(),
    deadline = null,
    dueDate = dueDate,
    archived = archived,
    endedAt = endedAt,
    createdAt = createdAt,
)

internal fun checkIn(
    taskId: String = "d1",
    date: String = "2026-12-03",
    at: String = isoAt("2026-12-03", "20:00"),
    makeup: Boolean = false,
    points: Double? = null,
    // id 里**不要带 at**：带了的话「只改时刻」的用例会连 id 一起变，
    // 指纹变了也说不清是 at 起的作用还是 id。
    // 业务上同一天同一任务本来就只有一条打卡，task+date 足够唯一。
    id: String = "$taskId@$date",
): CheckIn = CheckIn(
    id = id,
    taskId = taskId,
    date = date,
    at = at,
    makeup = makeup,
    points = points,
)

internal fun miss(id: String, taskId: String, date: String, points: Double = 2.0): PointMiss =
    PointMiss(id = id, taskId = taskId, date = date, points = points, at = isoAt(date, "23:30"))
