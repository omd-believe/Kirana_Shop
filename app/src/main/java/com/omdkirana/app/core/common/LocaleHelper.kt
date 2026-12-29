package com.omdkirana.app.core.common

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

object LocaleHelper {

    @Volatile
    private var currentCode: String = "en"

    fun applyLanguage(languageCode: String) {
        currentCode = languageCode.ifBlank { "en" }
        val locale = Locale(currentCode)
        Locale.setDefault(locale)
    }

    fun wrapContext(context: Context, languageCode: String = currentCode): Context {
        val code = languageCode.ifBlank { "en" }
        val locale = Locale(code)
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }
}
