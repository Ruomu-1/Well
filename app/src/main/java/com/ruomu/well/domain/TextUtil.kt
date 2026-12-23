package com.ruomu.well.domain

/**
 * 按「码点」处理字符串，而不是按 UTF-16 单元。
 *
 * 为什么需要：Kotlin 的 String 底层是 UTF-16，一个 emoji 占两个 code unit。
 * - `take(1)` 取昵称首字，遇到「🐱小明」会截出高位代理，界面上显示成「�」；
 * - `take(200)` 截聊天，可能正好把最后一个 emoji 切成半个，存库上行后变乱码。
 *
 * 这两个函数都放在 domain 里，纯函数、可单测。
 */

/** 最多保留 [max] 个「字」（emoji 整体算一个）。 */
fun String.takeCodePoints(max: Int): String {
    if (max <= 0) return ""
    val count = codePointCount(0, length)
    if (count <= max) return this
    return substring(0, offsetByCodePoints(0, max))
}

/** 有几个「字」（emoji 算一个，和界面上看到的字数一致）。 */
fun String.codePointLen(): Int = codePointCount(0, length)

/** 第一个「字」。空串返回空串。 */
fun String.firstCodePoint(): String {
    if (isEmpty()) return ""
    return substring(0, offsetByCodePoints(0, 1))
}
