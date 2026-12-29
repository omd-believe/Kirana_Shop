package com.omdkirana.app.core.catalog

import android.content.Context
import com.omdkirana.app.core.database.entity.MasterCatalogEntity

/**
 * Pure-Kotlin JSON parser & asset loader for maharashtra_master_catalog.json.
 * Works identically on Android runtime and pure JVM unit tests without org.json stubs.
 */
object MasterCatalogSeeder {

    fun parseFromJson(jsonText: String): List<MasterCatalogEntity> {
        val objects = splitTopLevelJsonObjects(jsonText)
        return objects.mapNotNull { objStr ->
            val fields = parseFlatJsonObject(objStr)
            val id = fields["id"] ?: return@mapNotNull null
            val canonicalName = fields["canonicalName"] ?: return@mapNotNull null
            MasterCatalogEntity(
                id = id,
                canonicalName = canonicalName,
                category = fields["category"].orEmpty(),
                brandName = fields["brandName"].orEmpty(),
                variantLabel = fields["variantLabel"].orEmpty(),
                defaultUnit = fields["defaultUnit"] ?: "pcs",
                defaultPricePaise = fields["defaultPricePaise"]?.toLongOrNull() ?: 0L,
                packSizeLabel = fields["packSizeLabel"].orEmpty(),
                aliasesCsv = fields["aliasesCsv"].orEmpty()
            )
        }
    }

    fun loadFromAssets(context: Context): List<MasterCatalogEntity> {
        return runCatching {
            context.assets.open("maharashtra_master_catalog.json").bufferedReader(Charsets.UTF_8).use {
                parseFromJson(it.readText())
            }
        }.getOrDefault(emptyList())
    }

    private fun splitTopLevelJsonObjects(text: String): List<String> {
        val result = mutableListOf<String>()
        var inString = false
        var escaped = false
        var depth = 0
        var startIdx = -1
        for (i in text.indices) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') {
                    if (depth == 0) startIdx = i
                    depth++
                } else if (ch == '}') {
                    depth--
                    if (depth == 0 && startIdx >= 0) {
                        result.add(text.substring(startIdx, i + 1))
                        startIdx = -1
                    }
                }
            }
        }
        return result
    }

    private fun parseFlatJsonObject(obj: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        var i = 0
        val n = obj.length

        fun skipWs() {
            while (i < n && (obj[i].isWhitespace() || obj[i] == '{' || obj[i] == ',' || obj[i] == ':')) i++
        }

        fun readJsonString(): String {
            if (i >= n || obj[i] != '"') return ""
            i++ // skip opening quote
            val sb = StringBuilder()
            while (i < n) {
                val ch = obj[i++]
                if (ch == '\\' && i < n) {
                    val esc = obj[i++]
                    sb.append(
                        when (esc) {
                            '"' -> '"'
                            '\\' -> '\\'
                            '/' -> '/'
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            else -> esc
                        }
                    )
                } else if (ch == '"') {
                    break
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        fun readUnquotedValue(): String {
            val start = i
            while (i < n && obj[i] != ',' && obj[i] != '}' && !obj[i].isWhitespace()) i++
            return obj.substring(start, i)
        }

        while (i < n) {
            skipWs()
            if (i >= n || obj[i] == '}') break
            if (obj[i] != '"') {
                i++
                continue
            }
            val key = readJsonString()
            skipWs()
            val value = if (i < n && obj[i] == '"') readJsonString() else readUnquotedValue()
            map[key] = value
        }
        return map
    }
}
