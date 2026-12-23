package com.ruomu.well.domain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/**
 * 日期选择器的「UTC 零点毫秒」互转。
 *
 * 被测函数在 `domain/DateUtil.kt`（`ui/sheet/TaskSheet.kt` 只是 import 使用），
 * 语义是「yyyy-MM-dd ↔ UTC 零点毫秒」：Material3 DatePicker 只认 UTC 零点，
 * 直接喂本地零点会差一天，所以这一对函数必须与默认时区无关。
 *
 * 每个用例都显式指定时区，测完复原，不依赖构建机配置。
 */
class PickerDateTest {
    // 改了全局默认时区就要还回去，否则后面跑的类全在别人留下的时区里
    @get:Rule
    val tzRule = TimeZoneRule()


    private val originalTimeZone: TimeZone = TimeZone.getDefault()

    /** 覆盖：普通日、年初、年末、闰日、美东夏令时切换的两天。 */
    private val dates = listOf(
        "2026-12-03",
        "2026-01-01",
        "2026-12-31",
        "2028-02-29",
        "2025-03-09", // 美东 DST 开始
        "2025-11-02", // 美东 DST 结束
    )

    private val zones = listOf("Asia/Shanghai", "America/New_York")

    @After
    fun restoreTimeZone() {
        TimeZone.setDefault(originalTimeZone)
    }

    private fun withZone(zoneId: String, block: () -> Unit) {
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zoneId))
            block()
        } finally {
            TimeZone.setDefault(originalTimeZone)
        }
    }

    private fun assertRoundTrip(zoneId: String, date: String) {
        assertEquals(
            "[$zoneId] $date 往返后应当还原",
            date,
            pickerMillisToDate(dateToPickerMillis(date)),
        )
    }

    // ------------------------------------------------- 判据 1 + 2：两时区往返一致

    @Test
    fun 往返一致_亚洲上海() {
        withZone("Asia/Shanghai") {
            dates.forEach { assertRoundTrip("Asia/Shanghai", it) }
        }
    }

    @Test
    fun 往返一致_美东纽约含夏令时切换日() {
        withZone("America/New_York") {
            dates.forEach { assertRoundTrip("America/New_York", it) }
        }
    }

    @Test
    fun 同一日期在两个时区得到完全相同的毫秒() {
        val shanghai = mutableMapOf<String, Long>()
        val newYork = mutableMapOf<String, Long>()
        withZone("Asia/Shanghai") { dates.forEach { shanghai[it] = dateToPickerMillis(it) } }
        withZone("America/New_York") { dates.forEach { newYork[it] = dateToPickerMillis(it) } }
        dates.forEach { d ->
            assertEquals("$d 的 UTC 零点毫秒不应随默认时区变化", shanghai[d], newYork[d])
        }
    }

    // ------------------------------------------------- 判据 3：是 UTC 零点不是本地零点

    @Test
    fun dateToPickerMillis_对应UTC零点而不是本地零点() {
        val date = "2026-12-03"
        withZone("Asia/Shanghai") {
            val millis = dateToPickerMillis(date)
            // 必须是整天的整数倍（UTC 零点）
            assertEquals("$date 应当是 UTC 零点", 0L, millis % 86_400_000L)
            // 按 UTC 拆开一看就是 2026-12-03 00:00:00.000
            val utc = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
            assertEquals(2026, utc.get(Calendar.YEAR))
            assertEquals(Calendar.DECEMBER, utc.get(Calendar.MONTH))
            assertEquals(3, utc.get(Calendar.DAY_OF_MONTH))
            assertEquals(0, utc.get(Calendar.HOUR_OF_DAY))
            assertEquals(0, utc.get(Calendar.MINUTE))
            assertEquals(0, utc.get(Calendar.SECOND))
            assertEquals(0, utc.get(Calendar.MILLISECOND))
            // 反证：它不是本地（UTC+8）零点。上海本地零点 = 前一天 16:00Z，比 UTC 零点早 8 小时
            val localMidnight = requireNotNull(parseDate(date)).time
            assertNotEquals("不能返回本地零点", localMidnight, millis)
            assertEquals(
                "UTC 零点应比上海本地零点晚 8 小时",
                8 * 3_600_000L,
                millis - localMidnight,
            )
        }
    }

    @Test
    fun dateToPickerMillis_负偏移时区同样是UTC零点() {
        val date = "2026-12-03"
        withZone("America/New_York") {
            val millis = dateToPickerMillis(date)
            assertEquals("$date 应当是 UTC 零点", 0L, millis % 86_400_000L)
            val utc = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
            assertEquals(3, utc.get(Calendar.DAY_OF_MONTH))
            // 纽约本地零点在 UTC 的 05:00，UTC 零点比它早 5 小时
            val localMidnight = requireNotNull(parseDate(date)).time
            assertNotEquals("不能返回本地零点", localMidnight, millis)
            assertEquals("UTC 零点应比纽约本地零点早 5 小时", 5 * 3_600_000L, localMidnight - millis)
        }
    }

    // ------------------------------------------------- 判据 4：非法输入不崩

    @Test
    fun pickerMillisToDate_零与负数不崩且返回合法日期() {
        zones.forEach { zoneId ->
            withZone(zoneId) {
                // 行为快照：0 = 1970-01-01T00:00:00Z，-1ms 落在 UTC 的 1969-12-31 23:59:59.999
                assertEquals("[$zoneId] 0 毫秒", "1970-01-01", pickerMillisToDate(0L))
                assertEquals("[$zoneId] -1 毫秒", "1969-12-31", pickerMillisToDate(-1L))
                assertEquals("[$zoneId] -1 天", "1969-12-31", pickerMillisToDate(-86_400_000L))
                // 返回值必须是合法的 yyyy-MM-dd，不能是空串或崩
                assertTrue(
                    "[$zoneId] 负数必须返回合法日期",
                    Regex("""\d{4}-\d{2}-\d{2}""").matches(pickerMillisToDate(-1L)),
                )
            }
        }
    }

    @Test
    fun dateToPickerMillis_非法日期串不崩且退回今天() {
        // parseDate 失败时代码走 `?: Date()`，也就是静默退化成「今天」，不抛异常。
        // **必须断言真的是「今天」**：原来只检查「是 UTC 零点 + 形如日期」，
        // 实现若写成 `?: Date(0)`，用户点开会看到 1970-01-01，测试照样绿。
        zones.forEach { zoneId ->
            withZone(zoneId) {
                // 「今天」要按**这个时区**算：纽约的 12-03 20:00 在 UTC 已经是 12-04，
                // 拿 UTC 的今天去比会差一天（这不是 bug，是时区的定义）
                val localToday = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                    .format(java.util.Date())
                listOf("abc", "", "2026-13-45").forEach { bad ->
                    val millis = dateToPickerMillis(bad)
                    assertEquals("[$zoneId] 非法输入 '$bad' 也应是 UTC 零点", 0L, millis % 86_400_000L)
                    assertEquals(
                        "[$zoneId] 非法输入 '$bad' 应退回今天",
                        localToday,
                        pickerMillisToDate(millis),
                    )
                }
            }
        }
    }
}
