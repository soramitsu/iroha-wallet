package org.sora.irohawallet.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

/** The languages of js/src/i18n that Android has fonts for, named as they name themselves. */
enum class WalletLanguage(val tag: String, val label: String) {
    English("en-US", "English"),
    Arabic("ar-SA", "العربية"),
    Azerbaijani("az-AZ", "Azərbaycanca"),
    Catalan("ca-ES", "Català"),
    Czech("cs-CZ", "Čeština"),
    German("de-DE", "Deutsch"),
    Spanish("es-ES", "Español"),
    Persian("fa-IR", "فارسی"),
    Finnish("fi-FI", "Suomi"),
    French("fr-FR", "Français"),
    Hebrew("he-IL", "עברית"),
    Hindi("hi-IN", "हिन्दी"),
    Hungarian("hu-HU", "Magyar"),
    Indonesian("id-ID", "Bahasa Indonesia"),
    Italian("it-IT", "Italiano"),
    Japanese("ja-JP", "日本語"),
    Korean("ko-KR", "한국어"),
    Malay("ms-MY", "Bahasa Melayu"),
    Norwegian("nb-NO", "Norsk bokmål"),
    Dutch("nl-NL", "Nederlands"),
    Polish("pl-PL", "Polski"),
    Portuguese("pt-PT", "Português"),
    Russian("ru-RU", "Русский"),
    Serbian("sr-RS", "Српски"),
    Slovenian("sl-SI", "Slovenščina"),
    Turkish("tr-TR", "Türkçe"),
    Ukrainian("uk-UA", "Українська"),
    Urdu("ur-PK", "اردو"),
    Vietnamese("vi-VN", "Tiếng Việt"),
    ChineseSimplified("zh-CN", "简体中文"),
    ChineseTraditional("zh-TW", "繁體中文"),
    ;

    val locale: Locale get() = Locale.forLanguageTag(tag)
    val isRightToLeft: Boolean get() = this == Arabic || this == Persian || this == Hebrew || this == Urdu

    companion object {
        fun forTag(tag: String?): WalletLanguage? = entries.firstOrNull { it.tag == tag }

        /** The first system language the wallet has, or English. */
        fun preferred(tags: List<String>): WalletLanguage = tags.firstNotNullOfOrNull { tag ->
            val locale = Locale.forLanguageTag(tag)
            when (locale.language) {
                "zh" -> if (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")) {
                    ChineseTraditional
                } else {
                    ChineseSimplified
                }
                "no", "nn" -> Norwegian
                else -> entries.firstOrNull { it.locale.language == locale.language }
            }
        } ?: English
    }
}

/** One language's phrases, keyed by the English one. A phrase without a translation stays English. */
@Immutable
class Copy(val language: WalletLanguage, private val messages: Map<String, String>) {
    fun t(key: String, vararg values: Pair<String, Any>): String {
        val text = messages[key] ?: key
        return values.fold(text) { result, (name, value) -> result.replace("{$name}", value.toString()) }
    }

    companion object {
        fun parse(language: WalletLanguage, json: String): Copy =
            Copy(language, Json.parseToJsonElement(json).jsonObject.mapValues { it.value.jsonPrimitive.content })
    }
}

val LocalCopy = staticCompositionLocalOf { Copy(WalletLanguage.English, emptyMap()) }

/** Always call this with a plain literal: design/generate.mjs collects the phrases from the source. */
@Composable
@ReadOnlyComposable
fun t(key: String, vararg values: Pair<String, Any>): String = LocalCopy.current.t(key, *values)
