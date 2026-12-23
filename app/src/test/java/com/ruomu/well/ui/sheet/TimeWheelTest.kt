package com.ruomu.well.ui.sheet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 截止时间滚轮的纯函数测试。
 *
 * 滚轮靠「很长的虚拟列表 + 取模」实现循环：下标算错一格，就会出现初始显示 22 点、
 * 保存成 23 点，或者滚到边界卡住不回到 0 的问题。
 */
class TimeWheelTest {

    @Test
    fun 初始下标对应输入值且回绕() {
        for (period in listOf(24, 60)) {
            for (v in 0 until period) {
                assertEquals(v, wheelValueAt(wheelIndexFor(v, period), period))
            }
            // 负下标也要回绕到合法值
            assertEquals(period - 1, wheelValueAt(-1, period))
        }
    }

    @Test
    fun 起始位置落在虚拟列表中间可以向两边滚() {
        for (period in listOf(24, 60)) {
            val idx = wheelIndexFor(0, period)
            val total = period * WHEEL_LOOP
            assertTrue("起点应能被后面的项接上", idx + 1 < total)
            assertTrue("起点前面要有足够的项往回滚", idx - 1 > 0)
            assertTrue("起点应远大于一个周期，避免滚过头撞墙", idx > period * 10)
        }
    }

    @Test
    fun 循环一圈回到同一个值() {
        for (period in listOf(24, 60)) {
            val start = wheelIndexFor(3, period)
            assertEquals(3, wheelValueAt(start + period, period))
            assertEquals(3, wheelValueAt(start - period, period))
        }
    }

    @Test
    fun 起始下标能除以周期整除() {
        // 选中的基准点必须是「一圈的开头」，否则取模出来的值会整体偏移
        for (period in listOf(24, 60)) {
            assertEquals(0, wheelBaseIndex(period) % period)
            assertEquals(0, wheelValueAt(wheelBaseIndex(period), period))
        }
    }
}
