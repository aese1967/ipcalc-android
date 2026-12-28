package com.aese.ipcalc.core

/**
 * Idioma de los textos. Android usa siempre español; la app de Windows deja elegir español o inglés.
 * Cada texto se escribe en el código en los dos idiomas con [t].
 */
object I18n {
    @Volatile
    var english: Boolean = false
}

/** Devuelve [es] o [en] según el idioma elegido. */
fun t(es: String, en: String): String = if (I18n.english) en else es
