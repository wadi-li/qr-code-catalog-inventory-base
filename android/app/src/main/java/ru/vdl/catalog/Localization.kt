package ru.vdl.catalog

import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate

fun tr(id: Int, vararg args: Any?): String {
    val locales = AppCompatDelegate.getApplicationLocales()
    val locale = if (locales.isEmpty) null else locales[0]
    val context = if (locale == null) App.instance else App.instance.createConfigurationContext(
        Configuration(App.instance.resources.configuration).apply { setLocale(locale) }
    )
    return if (args.isEmpty()) context.getString(id) else context.getString(id, *args)
}
