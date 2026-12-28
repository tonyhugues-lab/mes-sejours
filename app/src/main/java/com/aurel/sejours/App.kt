package com.aurel.sejours

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import org.osmdroid.config.Configuration
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val cfg = Configuration.getInstance()
        cfg.load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        cfg.userAgentValue = "MesSejours/1.0 (com.aurel.sejours)"
        cfg.osmdroidBasePath = File(filesDir, "osmdroid")
        cfg.osmdroidTileCache = File(cacheDir, "tiles")
        AppThemes.appliquer(this, AppThemes.lire(this))
        DebugLog.init(this)
        DebugLog.i("App", "démarrage de l'application")
        val precedent = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            DebugLog.e("CRASH", "exception non gérée dans « ${t.name} »", e)
            precedent?.uncaughtException(t, e)
        }
    }
}