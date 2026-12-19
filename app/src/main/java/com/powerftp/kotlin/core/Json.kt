package com.powerftp.kotlin.core

/**
 * Small dependency-free JSON reader/writer. Keeping this in plain Kotlin means the
 * storage and export code can be exercised by host-side JVM tests as well as Android.
 */
object Json {
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw IllegalArgumentException("Unexpected data after JSON value.")
        return value
    }

    fun stringify(value: Any?, pretty: Boolean = true): String {
        val builder = StringBuilder()
        writeValue(builder, value, pretty, 0)
        if (pretty) builder.append('\n')
        return builder.toString()
    }

    private fun writeValue(builder: StringBuilder, value: Any?, pretty: Boolean, depth: Int) {
        when (value) {
            null -> builder.append("null")
            is String -> writeString(builder, value)
            is Boolean -> builder.append(if (value) "true" else "false")
            is Int, is Long, is Short, is Byte -> builder.append(value.toString())
            is Float, is Double -> {
                val number = (value as Number).toDouble()
                if (number.isNaN() || number.isInfinite()) builder.append("null") else builder.append(number.toString())
            }
            is Map<*, *> -> {
                if (value.isEmpty()) {
                    builder.append("{}")
                    return
                }
                builder.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) builder.append(',')
                    first = false
                    if (pretty) builder.append('\n').append("  ".repeat(depth + 1))
                    writeString(builder, key?.toString() ?: "")
                    builder.append(if (pretty) ": " else ":")
                    writeValue(builder, item, pretty, depth + 1)
                }
                if (pretty) builder.append('\n').append("  ".repeat(depth))
                builder.append('}')
            }
            is Iterable<*> -> {
                val items = value.toList()
                if (items.isEmpty()) {
                    builder.append("[]")
                    return
                }
                builder.append('[')
                items.forEachIndexed { index, item ->
                    if (index > 0) builder.append(',')
                    if (pretty) builder.append('\n').append("  ".repeat(depth + 1))
                    writeValue(builder, item, pretty, depth + 1)
                }
                if (pretty) builder.append('\n').append("  ".repeat(depth))
                builder.append(']')
            }
            else -> writeString(builder, value.toString())
        }
    }

    private fun writeString(builder: StringBuilder, value: String) {
        builder.append('"')
        for (c in value) {
            when (c) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\b' -> builder.append("\\b")
                '\u000C' -> builder.append("\\f")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                else -> {
                    if (c < ' ') {
                        builder.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        builder.append(c)
                    }
                }
            }
        }
        builder.append('"')
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun atEnd(): Boolean = index >= text.length

        fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (index >= text.length) throw IllegalArgumentException("Unexpected end of JSON.")
            return when (val c = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> {
                    if (c == '-' || c.isDigit()) parseNumber() else {
                        throw IllegalArgumentException("Unexpected character '$c' at position $index.")
                    }
                }
            }
        }

        private fun parseLiteral(word: String, value: Any?): Any? {
            if (!text.startsWith(word, index)) throw IllegalArgumentException("Invalid JSON literal at position $index.")
            index += word.length
            return value
        }

        private fun parseNumber(): Any {
            val start = index
            if (text[index] == '-') index++
            while (index < text.length && text[index].isDigit()) index++
            var floating = false
            if (index < text.length && text[index] == '.') {
                floating = true
                index++
                while (index < text.length && text[index].isDigit()) index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                floating = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                while (index < text.length && text[index].isDigit()) index++
            }
            val token = text.substring(start, index)
            if (token.isEmpty() || token == "-") throw IllegalArgumentException("Invalid number at position $start.")
            return if (floating) token.toDouble() else token.toLongOrNull() ?: token.toDouble()
        }

        private fun parseString(): String {
            if (text[index] != '"') throw IllegalArgumentException("Expected a string at position $index.")
            index++
            val builder = StringBuilder()
            while (index < text.length) {
                val c = text[index++]
                when (c) {
                    '"' -> return builder.toString()
                    '\\' -> {
                        if (index >= text.length) throw IllegalArgumentException("Unterminated JSON string.")
                        when (val escape = text[index++]) {
                            '"' -> builder.append('"')
                            '\\' -> builder.append('\\')
                            '/' -> builder.append('/')
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) throw IllegalArgumentException("Invalid unicode escape.")
                                val hex = text.substring(index, index + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw IllegalArgumentException("Invalid unicode escape \\u$hex.")
                                builder.append(code.toChar())
                                index += 4
                            }
                            else -> throw IllegalArgumentException("Invalid JSON escape \\$escape.")
                        }
                    }
                    else -> builder.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string.")
        }

        private fun parseObject(): Map<String, Any?> {
            index++ // {
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (index < text.length && text[index] == '}') {
                index++
                return result
            }
            while (true) {
                skipWhitespace()
                if (index >= text.length || text[index] != '"') {
                    throw IllegalArgumentException("Expected an object key at position $index.")
                }
                val key = parseString()
                skipWhitespace()
                if (index >= text.length || text[index] != ':') {
                    throw IllegalArgumentException("Expected ':' at position $index.")
                }
                index++
                result[key] = parseValue()
                skipWhitespace()
                if (index >= text.length) throw IllegalArgumentException("Unterminated JSON object.")
                when (text[index]) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return result
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at position $index.")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            index++ // [
            val result = ArrayList<Any?>()
            skipWhitespace()
            if (index < text.length && text[index] == ']') {
                index++
                return result
            }
            while (true) {
                result.add(parseValue())
                skipWhitespace()
                if (index >= text.length) throw IllegalArgumentException("Unterminated JSON array.")
                when (text[index]) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return result
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position $index.")
                }
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
fun Any?.asJsonObject(): Map<String, Any?>? = this as? Map<String, Any?>

fun Map<String, Any?>.jsonString(key: String, fallback: String = ""): String =
    when (val value = this[key]) {
        null -> fallback
        is String -> value
        else -> value.toString()
    }

fun Map<String, Any?>.jsonInt(key: String, fallback: Int): Int =
    when (val value = this[key]) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: fallback
        else -> fallback
    }

fun Map<String, Any?>.jsonLong(key: String, fallback: Long): Long =
    when (val value = this[key]) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: fallback
        else -> fallback
    }

fun Map<String, Any?>.jsonBool(key: String, fallback: Boolean): Boolean =
    when (val value = this[key]) {
        is Boolean -> value
        is String -> value.equals("true", ignoreCase = true)
        is Number -> value.toInt() != 0
        else -> fallback
    }
