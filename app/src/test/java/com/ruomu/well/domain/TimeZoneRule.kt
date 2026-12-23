package com.ruomu.well.domain

import java.util.TimeZone
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * 让「改了全局时区」的测试自己把时区还回去。
 *
 * 为什么必须有：[TimeZone.setDefault] 是**进程级**状态，JUnit 在同一个 JVM 里顺序跑所有类。
 * 一个类把默认时区改成 UTC+9 又不还原，后面所有跟日期有关的用例都会在别的时区里跑，
 * 单跑绿、整套红（或者反过来）这种问题最难查。
 *
 * 用法：`@get:Rule val tz = TimeZoneRule()`，写在类体第一行。
 */
class TimeZoneRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                val before = TimeZone.getDefault()
                try {
                    base.evaluate()
                } finally {
                    TimeZone.setDefault(before)
                }
            }
        }
}
