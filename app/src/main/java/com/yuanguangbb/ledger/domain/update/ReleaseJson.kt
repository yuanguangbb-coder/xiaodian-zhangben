package com.yuanguangbb.ledger.domain.update

/**
 * 解析 GitHub Releases API 的 /releases/latest 响应。
 * 不引第三方 JSON 库：domain 层保持零依赖、单测可直接跑，
 * 这里带一个够用的极小 JSON 解析器，只服务于本文件的字段抽取。
 * 解析失败 / 没有 APK 资源 / 版本号不合法，一律返回 null（按没有新版处理，静默）。
 */
object ReleaseJson {

    fun parseLatest(json: String): ReleaseInfo? {
        val root = MiniJson.parse(json) as? JsonObj ?: return null
        val tag = root.str("tag_name")?.takeIf { it.isNotBlank() } ?: return null
        val versionParts = VersionCompare.parse(tag) ?: return null
        val assets = root.arr("assets") ?: return null
        val apk = assets.firstOrNull { item ->
            val obj = item as? JsonObj ?: return@firstOrNull false
            obj.str("name")?.endsWith(".apk", ignoreCase = true) == true &&
                !obj.str("browser_download_url").isNullOrBlank()
        } as? JsonObj ?: return null

        return ReleaseInfo(
            version = versionParts.joinToString("."),
            tag = tag,
            notes = root.str("body") ?: "",
            apkName = apk.str("name") ?: "app.apk",
            apkUrl = apk.str("browser_download_url")!!,
        )
    }
}

// ---------- 极小 JSON 解析（仅支持标准 JSON 的对象/数组/字符串/数字/布尔/null） ----------

internal sealed interface JsonValue
internal data class JsonObj(val map: Map<String, JsonValue>) : JsonValue {
    fun str(key: String): String? = (map[key] as? JsonStr)?.value
    fun arr(key: String): List<JsonValue>? = (map[key] as? JsonArr)?.items
}
internal data class JsonArr(val items: List<JsonValue>) : JsonValue
internal data class JsonStr(val value: String) : JsonValue
internal data class JsonNum(val raw: String) : JsonValue
internal data class JsonBool(val value: Boolean) : JsonValue
internal object JsonNull : JsonValue

internal object MiniJson {

    fun parse(text: String): JsonValue? = runCatching {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) null else value
    }.getOrNull()

    private class Parser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        fun parseValue(): JsonValue {
            skipWhitespace()
            if (atEnd()) fail()
            return when (text[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonStr(parseString())
                't' -> { expect("true"); JsonBool(true) }
                'f' -> { expect("false"); JsonBool(false) }
                'n' -> { expect("null"); JsonNull }
                else -> parseNumber()
            }
        }

        private fun parseObject(): JsonObj {
            pos++ // {
            val map = LinkedHashMap<String, JsonValue>()
            skipWhitespace()
            if (!atEnd() && text[pos] == '}') {
                pos++
                return JsonObj(map)
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                if (atEnd() || text[pos] != ':') fail()
                pos++
                map[key] = parseValue()
                skipWhitespace()
                if (atEnd()) fail()
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonObj(map)
                    }
                    else -> fail()
                }
            }
        }

        private fun parseArray(): JsonArr {
            pos++ // [
            val items = ArrayList<JsonValue>()
            skipWhitespace()
            if (!atEnd() && text[pos] == ']') {
                pos++
                return JsonArr(items)
            }
            while (true) {
                items.add(parseValue())
                skipWhitespace()
                if (atEnd()) fail()
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return JsonArr(items)
                    }
                    else -> fail()
                }
            }
        }

        private fun parseString(): String {
            if (atEnd() || text[pos] != '"') fail()
            pos++
            val sb = StringBuilder()
            while (!atEnd()) {
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) fail()
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) fail()
                                val code = text.substring(pos, pos + 4).toIntOrNull(16) ?: fail()
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail()
                        }
                    }
                    else -> sb.append(c)
                }
            }
            fail()
        }

        private fun parseNumber(): JsonNum {
            val start = pos
            while (!atEnd() && text[pos] in "-+0123456789.eE") pos++
            if (pos == start) fail()
            return JsonNum(text.substring(start, pos))
        }

        private fun expect(literal: String) {
            if (!text.regionMatches(pos, literal, 0, literal.length)) fail()
            pos += literal.length
        }

        private fun fail(): Nothing = throw IllegalArgumentException("bad json at $pos")
    }
}
