package com.ruomu.well.data

/**
 * 极小的 JSON 拼装工具，只负责「把字符串拼成合法的 JSON 文本」。
 *
 * 为什么不用 org.json：它在 JVM 单测里只是个会抛 not-mocked 的空壳，
 * 用了就没法给同步载荷写单测。这里只做转义和拼接，输出内容可以直接断言。
 * 解析服务器回复仍然用 org.json（只在真机/安卓上跑，不需要单测）。
 */
object Json {

    fun str(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch.code < 0x20) sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun num(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()

    fun num(value: Int): String = value.toString()

    fun bool(value: Boolean): String = if (value) "true" else "false"

    /** null 字段写成 JSON 的 null，不要写成空字符串——服务器要区分「没有」和「空」。 */
    fun nullableStr(value: String?): String = if (value == null) "null" else str(value)

    fun obj(fields: List<Pair<String, String>>): String =
        fields.joinToString(separator = ",", prefix = "{", postfix = "}") { (k, v) -> "${str(k)}:$v" }

    fun obj(vararg fields: Pair<String, String>): String = obj(fields.toList())

    fun arr(items: List<String>): String = items.joinToString(separator = ",", prefix = "[", postfix = "]")
}
