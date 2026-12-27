package com.aurel.sejours

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/** Choix du thème de l'app : light, dark ou system. */
object AppThemes {
    private const val PREFS = "prefs"
    private const val CLE = "theme"

    fun lire(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE, "system") ?: "system"

    fun appliquer(ctx: Context, nom: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CLE, nom).apply()
        AppCompatDelegate.setDefaultNightMode(mode(nom))
    }

    private fun mode(nom: String) = when (nom) {
        "light" -> AppCompatDelegate.MODE_NIGHT_NO
        "dark" -> AppCompatDelegate.MODE_NIGHT_YES
        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    }
}