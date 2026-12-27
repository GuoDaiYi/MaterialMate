package com.materialmate.app.data.ai

/**
 * Pure-Kotlin JSON parser and serializer for the OpenAI-compatible AI client,
 * tool schemas, and local chat history persistence.
 *
 * Keeps production free of extra JSON dependencies and avoids `org.json`
 * stub failures in JVM unit tests.
 */
object AiJson {

    private const val MAX_DEPTH = 64

    class FormatException(message: String) : IllegalArgumentException(message)

    fun parse(text: String): Any? = Reader(text).parse()

    fun parseObject(text: String): Map<String, Any?> {
        val value = parse(text)
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?> ?: throw FormatException("JSON root is not an object")
    }

    fun stringify(value: Any?): String = buildString {
        appendValue(value, depth = 0)
    }

    private fun StringBuilder.appendValue(value: Any?, depth: Int) {
        if (depth > MAX_DEPTH) throw FormatException("JSON nesting exceeds limit")
        when (value) {
            null -> append("null")
            is Boolean -> append(if (value) "true" else "false")
            is Number -> {
                val asDouble = value.toDouble()
                if (asDouble.isNaN() || asDouble.isInfinite()) {
                    append("null")
                } else {
                    append(value.toString())
                }
            }
            is String -> appendEscapedString(value)
            is Map<*, *> -> {
                append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) append(',')
                    first = false
                    appendEscapedString(k?.toString().orEmpty())
                    append(':')
                    appendValue(v, depth + 1)
                }
                append('}')
            }
            is Iterable<*> -> {
                append('[')
                var first = true
                for (item in value) {
                    if (!first) append(',')
                    first = false
                    appendValue(item, depth + 1)
                }
                append(']')
            }
            is Array<*> -> {
                append('[')
                for (i in value.indices) {
                    if (i > 0) append(',')
                    appendValue(value[i], depth + 1)
                }
                append(']')
            }
            else -> appendEscapedString(value.toString())
        }
    }

    private fun StringBuilder.appendEscapedString(value: String) {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u")
                    append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }

    private class Reader(private val text: String) {
        private var position = 0

        fun parse(): Any? {
            skipWhitespace()
            val value = readValue(depth = 0)
            skipWhitespace()
            if (position != text.length) fail("Unexpected trailing characters in JSON")
            return value
        }

        private fun readValue(depth: Int): Any? {
            if (depth > MAX_DEPTH) fail("JSON nesting too deep")
            skipWhitespace()
            if (position >= text.length) fail("Unexpected end of JSON")
            return when (val ch = text[position]) {
                '{' -> readObject(depth + 1)
                '[' -> readArray(depth + 1)
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> if (ch == '-' || ch in '0'..'9') readNumber() else fail("Invalid character in JSON: $ch")
            }
        }

        private fun readObject(depth: Int): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val result = LinkedHashMap<String, Any?>()
            if (peek() == '}') {
                position++
                return result
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') fail("Expected string key in JSON object")
                val key = readString()
                skipWhitespace()
                expect(':')
                result[key] = readValue(depth)
                skipWhitespace()
                when (peek()) {
                    ',' -> position++
                    '}' -> {
                        position++
                        return result
                    }
                    else -> fail("Expected ',' or '}' in JSON object")
                }
            }
        }

        private fun readArray(depth: Int): List<Any?> {
            expect('[')
            skipWhitespace()
            val result = ArrayList<Any?>()
            if (peek() == ']') {
                position++
                return result
            }
            while (true) {
                result += readValue(depth)
                skipWhitespace()
                when (peek()) {
                    ',' -> position++
                    ']' -> {
                        position++
                        return result
                    }
                    else -> fail("Expected ',' or ']' in JSON array")
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val result = StringBuilder()
            while (position < text.length) {
                val ch = text[position++]
                when {
                    ch == '"' -> return result.toString()
                    ch == '\\' -> {
                        if (position >= text.length) fail("Incomplete escape sequence in JSON string")
                        when (val escaped = text[position++]) {
                            '"' -> result.append('"')
                            '\\' -> result.append('\\')
                            '/' -> result.append('/')
                            'b' -> result.append('\b')
                            'f' -> result.append('\u000C')
                            'n' -> result.append('\n')
                            'r' -> result.append('\r')
                            't' -> result.append('\t')
                            'u' -> {
                                if (position + 4 > text.length) fail("Incomplete unicode escape in JSON string")
                                val hex = text.substring(position, position + 4)
                                val code = hex.toIntOrNull(16) ?: fail("Invalid unicode escape: \\u$hex")
                                result.append(code.toChar())
                                position += 4
                            }
                            else -> fail("Unsupported escape sequence: \\$escaped")
                        }
                    }
                    ch.code < 0x20 -> fail("Unescaped control character in JSON string")
                    else -> result.append(ch)
                }
            }
            fail("Unterminated JSON string")
        }

        private fun readNumber(): Number {
            val start = position
            if (peek() == '-') position++
            if (peek() == '0') {
                position++
            } else {
                val digitsStart = position
                while (peek()?.isDigit() == true) position++
                if (position == digitsStart) fail("Invalid number in JSON")
            }
            var floating = false
            if (peek() == '.') {
                floating = true
                position++
                val fractionStart = position
                while (peek()?.isDigit() == true) position++
                if (position == fractionStart) fail("Missing fractional digits in JSON number")
            }
            if (peek() == 'e' || peek() == 'E') {
                floating = true
                position++
                if (peek() == '+' || peek() == '-') position++
                val exponentStart = position
                while (peek()?.isDigit() == true) position++
                if (position == exponentStart) fail("Missing exponent digits in JSON number")
            }
            val token = text.substring(start, position)
            return if (floating) {
                token.toDoubleOrNull() ?: fail("JSON number out of range: $token")
            } else {
                token.toLongOrNull() ?: token.toDoubleOrNull() ?: fail("JSON number out of range: $token")
            }
        }

        private fun readLiteral(literal: String, value: Any?): Any? {
            if (!text.startsWith(literal, position)) fail("Invalid JSON literal")
            position += literal.length
            return value
        }

        private fun expect(expected: Char) {
            if (peek() != expected) fail("Expected '$expected' in JSON")
            position++
        }

        private fun peek(): Char? = text.getOrNull(position)

        private fun skipWhitespace() {
            while (position < text.length && text[position] in " \t\r\n") position++
        }

        private fun fail(message: String): Nothing = throw FormatException(message)
    }
}

fun Map<*, *>.str(key: String): String? = this[key] as? String

fun Map<*, *>.int(key: String): Int? = when (val v = this[key]) {
    is Number -> v.toInt()
    is String -> v.trim().toIntOrNull()
    else -> null
}

fun Map<*, *>.long(key: String): Long? = when (val v = this[key]) {
    is Number -> v.toLong()
    is String -> v.trim().toLongOrNull()
    else -> null
}

fun Map<*, *>.double(key: String): Double? = when (val v = this[key]) {
    is Number -> v.toDouble()
    is String -> v.trim().toDoubleOrNull()
    else -> null
}

fun Map<*, *>.bool(key: String): Boolean? = when (val v = this[key]) {
    is Boolean -> v
    is String -> when (v.trim().lowercase()) {
        "true" -> true
        "false" -> false
        else -> null
    }
    else -> null
}

@Suppress("UNCHECKED_CAST")
fun Map<*, *>.obj(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>

fun Map<*, *>.arr(key: String): List<Any?>? = this[key] as? List<Any?>
