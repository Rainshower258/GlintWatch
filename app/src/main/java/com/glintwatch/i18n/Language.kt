package com.glintwatch.i18n

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.util.Locale
import kotlin.properties.ReadOnlyProperty

enum class AppLanguage(val key: String) {
    SYSTEM("system"), CHINESE("zh"), ENGLISH("en");

    fun resolve(primary: Locale): Locale = when (this) {
        SYSTEM -> if (primary.language == "zh") Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH
        CHINESE -> Locale.SIMPLIFIED_CHINESE
        ENGLISH -> Locale.ENGLISH
    }

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/** A fixed locale for resource lookup and numeric formatting, also usable by background detectors. */
internal class Strings(val locale: Locale, private val lookup: (Int) -> String) {
    fun msg(@StringRes id: Int, vararg args: Any?): String {
        val template = lookup(id)
        return if (args.isEmpty()) template else String.format(locale, template, *args)
    }
}

internal object AppText {
    private var active by mutableStateOf<Strings?>(null)
    val current get() = checkNotNull(active)
    lateinit var chinese: Strings
        private set
    lateinit var english: Strings
        private set

    fun install(zh: Strings, en: Strings, locale: Locale) {
        chinese = zh
        english = en
        select(locale)
    }

    fun select(locale: Locale) {
        active = if (locale.language == "zh") chinese else english
    }
}

internal fun msg(@StringRes id: Int, vararg args: Any?) = AppText.current.msg(id, *args)

/** Build the catalog lazily once per language. Never change the process-wide locale. */
internal class Localized<T>(build: Strings.() -> T) : ReadOnlyProperty<Any?, T> {
    val zh by lazy { AppText.chinese.build() }
    private val en by lazy { AppText.english.build() }

    override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>): T =
        if (AppText.current === AppText.chinese) zh else en
}

internal class LanguageSettings(private val app: Context) {
    private val preferences = app.getSharedPreferences("display", Context.MODE_PRIVATE)
    var selected by mutableStateOf(AppLanguage.fromKey(preferences.getString("language", null)))
        private set

    private fun effectiveLocale() = selected.resolve(Resources.getSystem().configuration.locales[0])

    init {
        fun strings(locale: Locale): Strings {
            val override = Configuration().apply { setLocale(locale) }
            val resources = app.createConfigurationContext(override).resources
            return Strings(locale, resources::getString)
        }
        AppText.install(strings(Locale.SIMPLIFIED_CHINESE), strings(Locale.ENGLISH), effectiveLocale())
    }

    fun select(language: AppLanguage) {
        if (language == selected) return
        selected = language
        preferences.edit { putString("language", language.key) }
        refresh()
    }

    fun refresh() = AppText.select(effectiveLocale())
}

/** Retained scanner status is rendered on demand, including after a language switch. */
@ConsistentCopyVisibility
data class UiMessage private constructor(
    @param:StringRes private val id: Int,
    private val args: List<Any?>,
    private val literal: String?,
) {
    constructor(@StringRes id: Int, vararg args: Any?) : this(id, args.toList(), null)

    fun render(): String = literal ?: msg(id, *args.toTypedArray())

    companion object {
        fun literal(value: String) = UiMessage(0, emptyList(), value)
    }
}
