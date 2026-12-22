package com.materialmate.app.data.update

import java.net.URI

internal const val UPDATE_MAX_APK_BYTES: Long = 300L * 1024L * 1024L

internal class UpdateFormatException(message: String) : Exception(message)

/**
 * GitHub's public "latest release" payload is a small, external JSON document.
 * A deliberately small recursive-descent parser keeps production free of extra
 * JSON dependencies and lets JVM tests exercise malformed payloads directly.
 */
internal object MinimalJson {
    fun parse(text: String): Any? = Reader(text).parse()

    private class Reader(private val text: String) {
        private var position = 0

        fun parse(): Any? {
            skipWhitespace()
            val value = readValue(depth = 0)
            skipWhitespace()
            if (position != text.length) fail("JSON 末尾存在多余内容")
            return value
        }

        private fun readValue(depth: Int): Any? {
            if (depth > 64) fail("JSON 嵌套层级过深")
            skipWhitespace()
            if (position >= text.length) fail("JSON 提前结束")
            return when (val ch = text[position]) {
                '{' -> readObject(depth + 1)
                '[' -> readArray(depth + 1)
                '"' -> readString()
                't' -> readLiteral("true", value = true)
                'f' -> readLiteral("false", value = false)
                'n' -> readLiteral("null", value = null)
                else -> if (ch == '-' || ch in '0'..'9') readNumber() else fail("JSON 含有非法字符")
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
                if (peek() != '"') fail("JSON 对象键必须是字符串")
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
                    else -> fail("JSON 对象缺少逗号或右花括号")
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
                    else -> fail("JSON 数组缺少逗号或右方括号")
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
                        if (position >= text.length) fail("JSON 转义不完整")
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
                                if (position + 4 > text.length) fail("JSON Unicode 转义不完整")
                                val hex = text.substring(position, position + 4)
                                val code = hex.toIntOrNull(16) ?: fail("JSON Unicode 转义非法")
                                result.append(code.toChar())
                                position += 4
                            }
                            else -> fail("JSON 不支持的转义字符：$escaped")
                        }
                    }
                    ch.code < 0x20 -> fail("JSON 字符串包含未转义控制字符")
                    else -> result.append(ch)
                }
            }
            fail("JSON 字符串未闭合")
        }

        private fun readNumber(): Number {
            val start = position
            if (peek() == '-') position++
            if (peek() == '0') {
                position++
            } else {
                val digitsStart = position
                while (peek()?.isDigit() == true) position++
                if (position == digitsStart) fail("JSON 数字格式非法")
            }
            var floating = false
            if (peek() == '.') {
                floating = true
                position++
                val fractionStart = position
                while (peek()?.isDigit() == true) position++
                if (position == fractionStart) fail("JSON 数字小数部分缺失")
            }
            if (peek() == 'e' || peek() == 'E') {
                floating = true
                position++
                if (peek() == '+' || peek() == '-') position++
                val exponentStart = position
                while (peek()?.isDigit() == true) position++
                if (position == exponentStart) fail("JSON 数字指数部分缺失")
            }
            val token = text.substring(start, position)
            return if (floating) {
                token.toDoubleOrNull() ?: fail("JSON 数字超出范围")
            } else {
                token.toLongOrNull() ?: token.toDoubleOrNull() ?: fail("JSON 数字超出范围")
            }
        }

        private fun readLiteral(literal: String, value: Any?): Any? {
            if (!text.startsWith(literal, position)) fail("JSON 字面量非法")
            position += literal.length
            return value
        }

        private fun expect(expected: Char) {
            if (peek() != expected) fail("JSON 缺少 '$expected'")
            position++
        }

        private fun peek(): Char? = text.getOrNull(position)

        private fun skipWhitespace() {
            while (position < text.length && text[position] in " \t\r\n") position++
        }

        private fun fail(message: String): Nothing = throw UpdateFormatException(message)
    }
}

/** Strict parser for `GET /repos/GuoDaiYi/MaterialMate/releases/latest`. */
object GitHubReleaseParser {
    private val sha256Pattern = Regex("^sha256:([0-9a-fA-F]{64})$")

    fun parse(json: String): UpdateRelease {
        val root = try {
            MinimalJson.parse(json) as? Map<*, *>
                ?: throw UpdateFormatException("更新信息不是 JSON 对象")
        } catch (error: UpdateFormatException) {
            throw error
        } catch (error: Exception) {
            throw UpdateFormatException("无法解析更新信息")
        }

        if (root["draft"] == true) throw UpdateFormatException("草稿版本不可用于更新")
        if (root["prerelease"] == true) throw UpdateFormatException("暂不提供预发布版本更新")

        val tagName = root.requiredText("tag_name", "版本标签")
        val versionName = UpdateVersion.normalize(tagName)
            ?: throw UpdateFormatException("版本标签格式无法识别：$tagName")
        val title = (root["name"] as? String)?.trim().orEmpty().ifBlank { tagName }
        val notes = (root["body"] as? String)?.trim().orEmpty()
        val releaseUrl = requireHttps(root["html_url"], "Release 页面")
        val assets = (root["assets"] as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            .orEmpty()
        val apkAssets = assets.filter { asset ->
            val name = asset["name"] as? String
            name != null && name.isNotBlank() && name.endsWith(".apk", ignoreCase = true)
        }
        if (apkAssets.isEmpty()) throw UpdateFormatException("最新版本未提供 APK 安装包")

        fun exact(name: String): Map<*, *>? =
            apkAssets.firstOrNull { asset ->
                (asset["name"] as? String).equals(name, ignoreCase = true)
            }

        val signedName = "MaterialMate-$tagName.apk"
        val debugName = "MaterialMate-$tagName-debug.apk"
        val asset = exact(signedName)
            ?: exact(debugName)
            ?: apkAssets.firstOrNull { asset ->
                (asset["name"] as? String).orEmpty().startsWith("MaterialMate-", ignoreCase = true)
            }
            ?: apkAssets.first()

        val assetName = asset.requiredText("name", "安装包文件名")
        val downloadUrl = requireHttps(asset["browser_download_url"], "安装包下载地址")
        val sizeBytes = (asset["size"] as? Number)?.toLong()
            ?: throw UpdateFormatException("安装包缺少大小信息")
        if (sizeBytes !in 1..UPDATE_MAX_APK_BYTES) {
            throw UpdateFormatException("安装包大小异常")
        }
        val digestValue = asset["digest"]
        val sha256 = when {
            digestValue == null -> null
            digestValue is String && digestValue.isBlank() -> null
            digestValue is String -> {
                val match = sha256Pattern.matchEntire(digestValue.trim())
                    ?: throw UpdateFormatException("安装包摘要格式异常")
                match.groupValues[1].lowercase()
            }
            else -> throw UpdateFormatException("安装包摘要格式异常")
        }

        return UpdateRelease(
            versionName = versionName,
            tagName = tagName,
            title = title,
            notes = notes,
            releaseUrl = releaseUrl,
            assetName = assetName,
            downloadUrl = downloadUrl,
            sizeBytes = sizeBytes,
            sha256 = sha256
        )
    }

    private fun Map<*, *>.requiredText(key: String, label: String): String =
        (this[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw UpdateFormatException("更新信息缺少${label}")

    private fun requireHttps(value: Any?, label: String): String {
        val raw = (value as? String)?.trim().orEmpty()
        val uri = runCatching { URI(raw) }.getOrNull()
        if (uri == null || !uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) {
            throw UpdateFormatException("${label}不是安全的 HTTPS 地址")
        }
        return raw
    }
}
