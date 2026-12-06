package com.ainasa.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * SPEC §15.0 the full backup: one zip with the database file and all settings. The settings are
 * written with their types (DataStore keys are typed), as `{"format": 1, "settings": {"Name": {"int": 84}, …}}`.
 */
object FullBackup {
    const val SUFFIX = "_ainasa_backup.zip"
    const val DB_ENTRY = "ainasalib.db"
    const val SETTINGS_ENTRY = "settings.json"
    const val INFO_ENTRY = "info.txt"
    private const val FORMAT = 1

    /**
     * settings the restore leaves as they are on this phone: the bedtime in progress, whether the
     * battery question was asked (the new installation has to ask again) and the backup folder
     * (the one the backup was just found in)
     */
    val KEEP = setOf("Bedtime", "AskedBattery", "FolderDatabaseBackup")

    private val json = Json { prettyPrint = true }

    fun encodeSettings(values: Map<String, Any>): String = json.encodeToString(JsonObject.serializer(), buildJsonObject {
        put("format", FORMAT)
        put("settings", JsonObject(values.toSortedMap().mapValues { (_, v) ->
            when (v) {
                is Boolean -> JsonObject(mapOf("boolean" to JsonPrimitive(v)))
                is Int -> JsonObject(mapOf("int" to JsonPrimitive(v)))
                is Long -> JsonObject(mapOf("long" to JsonPrimitive(v)))
                is Float -> JsonObject(mapOf("float" to JsonPrimitive(v)))
                is Double -> JsonObject(mapOf("double" to JsonPrimitive(v)))
                is String -> JsonObject(mapOf("string" to JsonPrimitive(v)))
                is Set<*> -> JsonObject(mapOf("strings" to JsonArray(v.map { JsonPrimitive(it.toString()) })))
                else -> error("setting of an unknown type: ${v::class.simpleName}")
            }
        }))
    })

    /** the settings with their types; unknown types are skipped (a newer format) */
    fun decodeSettings(text: String): Map<String, Any> {
        val root = Json.parseToJsonElement(text).jsonObject
        val format = root["format"]?.jsonPrimitive?.content?.toIntOrNull()
        require(format == FORMAT) { "settings format ${format ?: "?"} is not known" }
        val out = LinkedHashMap<String, Any>()
        for ((name, e) in root["settings"]?.jsonObject ?: return out) {
            val (type, v) = e.jsonObject.entries.singleOrNull() ?: continue
            out[name] = when (type) {
                "boolean" -> v.jsonPrimitive.booleanOrNull ?: continue
                "int" -> v.jsonPrimitive.content.toIntOrNull() ?: continue
                "long" -> v.jsonPrimitive.content.toLongOrNull() ?: continue
                "float" -> v.jsonPrimitive.content.toFloatOrNull() ?: continue
                "double" -> v.jsonPrimitive.content.toDoubleOrNull() ?: continue
                "string" -> v.jsonPrimitive.content
                "strings" -> v.jsonArray.map { it.jsonPrimitive.content }.toSet()
                else -> continue
            }
        }
        return out
    }

    /** the human-readable part of the zip: what it holds */
    fun info(version: String, stamp: String, counts: List<Pair<String, Int>>, settings: Int) =
        (listOf("ainasa backup", "made on $stamp by ainasa $version") + counts.map { (what, n) -> "$what: $n" } + "settings: $settings")
            .joinToString("\n", postfix = "\n")
}
