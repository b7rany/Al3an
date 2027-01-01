package com.bahrani.zikrni

import android.content.Context
import android.net.Uri

object DhikrSource {
    private const val PREFS = "zikrni_settings"
    private const val URI_KEY = "adhkar_document_uri"

    fun load(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val selectedUri = prefs.getString(URI_KEY, null)
        if (!selectedUri.isNullOrBlank()) {
            try {
                val uri = Uri.parse(selectedUri)
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                if (text != null) return filterLines(text)
            } catch (_: Exception) {
                // If the selected document is unavailable, fall back to the bundled file.
            }
        }
        return try {
            context.assets.open("adhkar.txt").bufferedReader(Charsets.UTF_8).use {
                filterLines(it.readText())
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveDocument(context: Context, uri: Uri) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(URI_KEY, uri.toString())
            .apply()
    }

    private fun filterLines(text: String): List<String> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .filter { isSuitableDhikrLine(it) }
            .toList()

    private fun isSuitableDhikrLine(line: String): Boolean {
        val normalized = line.replace("ـ", "").lowercase()
        val disallowedTerms = listOf(
            "لعن", "الروافض", "الشيعه", "الشيعة", "الحوث", "المتحوث",
            "الزنابيل", "يسب الصحابه", "يسب الصحابة", "يطعن بعرض",
            "يقاتل اهل السنه", "يقاتل أهل السنة"
        )
        return disallowedTerms.none { normalized.contains(it) }
    }
}
