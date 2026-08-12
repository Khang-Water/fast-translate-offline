package com.example.translationapp.site

import android.content.Context
import com.example.translationapp.engine.Lang
import org.json.JSONObject

data class SafetyPhrase(
    val id: String,
    val textByLanguage: Map<Lang, String>,
    val audioAssetByLanguage: Map<Lang, String>,
)

class SafetyPhraseCatalog private constructor(
    val approvedBy: String,
    private val phrases: Map<String, SafetyPhrase>,
) {
    val isApproved: Boolean = approvedBy.isNotBlank() && phrases.isNotEmpty()

    fun all(): List<SafetyPhrase> = if (isApproved) phrases.values.toList() else emptyList()

    fun find(id: String): SafetyPhrase? = if (isApproved) phrases[id] else null

    companion object {
        fun load(context: Context): SafetyPhraseCatalog {
            val json = context.assets.open("site/safety_phrases.json").bufferedReader().use { it.readText() }
            return parse(json)
        }

        internal fun parse(raw: String): SafetyPhraseCatalog {
            val root = JSONObject(raw)
            require(root.getInt("version") == 1) { "Unsupported safety catalog version" }
            val approvedBy = root.optString("approvedBy", "").trim()
            val array = root.getJSONArray("phrases")
            val phrases = buildMap {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    val id = item.getString("id").trim()
                    require(id.isNotEmpty() && id !in this) { "Invalid duplicate safety phrase id" }
                    val texts = item.getJSONObject("text")
                    val audio = item.getJSONObject("audio")
                    put(
                        id,
                        SafetyPhrase(
                            id = id,
                            textByLanguage = Lang.entries.associateWith { lang ->
                                texts.getString(lang.name).trim().also { require(it.isNotEmpty()) }
                            },
                            audioAssetByLanguage = Lang.entries.associateWith { lang ->
                                audio.getString(lang.name).trim().also { require(it.isNotEmpty()) }
                            },
                        ),
                    )
                }
            }
            return SafetyPhraseCatalog(approvedBy, phrases)
        }
    }
}
