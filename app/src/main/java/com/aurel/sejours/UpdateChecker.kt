package com.aurel.sejours

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Mise à jour automatique : compare la dernière release GitHub (tag « vN »)
 *  au versionCode installé ; si plus récente, propose de télécharger et
 *  installer l'APK (FileProvider + demande d'autorisation « sources inconnues »). */
object UpdateChecker {

    private const val REPO = "tonyhugues-lab/mes-sejours"

    /**
     * Scope dédié : [UpdateChecker] est un objet process, sans activité à
     * surveiller — ni lifecycleScope, ni GlobalScope. Comportement d'origine
     * conservé : vérification et téléchargement se poursuivent même si
     * l'activité appelante est détruite en cours de route.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun verifier(activity: Activity) {
        scope.launch {
            // Requête GitHub en IO ; la suite (dialogue) revient sur le fil
            // principal (scope).
            val maj = withContext(Dispatchers.IO) { verifierSurGithub() }
            if (maj == null) return@launch
            val (num, url, nom) = maj
            if (num > codeActuel(activity)) proposerMaj(activity, num, url, nom)
        }
    }

    @Suppress("DEPRECATION")
    private fun codeActuel(activity: Activity): Int =
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionCode

    /** Dernière release publique : (numéro du tag, URL de l'APK, nom du fichier). */
    private fun verifierSurGithub(): Triple<Int, String, String>? {
        return try {
            val u = URL("https://api.github.com/repos/$REPO/releases/latest")
            val c = u.openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("User-Agent", "MesSejours/1.0 (application Android)")
            c.setRequestProperty("Accept", "application/vnd.github+json")
            val text = c.inputStream.bufferedReader().use { it.readText() }
            val obj = JSONObject(text)
            val tag = obj.optString("tag_name")
            val num = tag.filter { it.isDigit() }.toIntOrNull() ?: return null
            val assets = obj.optJSONArray("assets") ?: return null
            var url: String? = null
            var nom = "maj.apk"
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val n = a.optString("name")
                if (n.endsWith(".apk")) {
                    url = a.optString("browser_download_url")
                    nom = n
                }
            }
            if (url == null) return null
            Triple(num, url, nom)
        } catch (e: Exception) {
            DebugLog.e("MAJ", "vérification GitHub échouée", e)
            null
        }
    }

    private fun proposerMaj(activity: Activity, num: Int, url: String, nom: String) {
        MaterialAlertDialogBuilder(activity)
            .setTitle("Mise à jour disponible")
            .setMessage("La version v$num est disponible sur GitHub.\nTélécharger et installer maintenant ?")
            .setPositiveButton("Installer") { _, _ -> telecharger(activity, num, url) }
            .setNegativeButton("Plus tard", null)
            .show()
    }

    private fun telecharger(activity: Activity, num: Int, url: String) {
        val tv = android.widget.TextView(activity).also {
            it.setPadding(64, 40, 64, 8)
            it.text = "Téléchargement de la version v$num…"
        }
        val dlg = MaterialAlertDialogBuilder(activity)
            .setTitle("Téléchargement")
            .setView(tv)
            .setCancelable(false)
            .create()
        dlg.show()
        // Téléchargement de l'APK en IO ; la suite (dialogue/installation)
        // revient sur le fil principal (scope).
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val dir = File(activity.cacheDir, "update").apply { mkdirs() }
                    val f = File(dir, "sejours-v$num.apk")
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 15000
                    c.readTimeout = 60000
                    c.instanceFollowRedirects = true
                    c.inputStream.use { input ->
                        f.outputStream().use { output -> input.copyTo(output) }
                    }
                    f
                } catch (e: Exception) {
                    DebugLog.e("MAJ", "téléchargement échoué", e)
                    null
                }
            }
            if (dlg.isShowing) dlg.dismiss()
            if (ok == null) {
                toast(activity, "Téléchargement impossible")
            } else {
                installer(activity, ok)
            }
        }
    }

    private fun installer(activity: Activity, apk: File) {
        try {
            if (Build.VERSION.SDK_INT >= 26 &&
                !activity.packageManager.canRequestPackageInstalls()
            ) {
                toast(activity, "Autorise d'abord l'installation depuis l'application")
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    )
                )
                return
            }
            val uri = FileProvider.getUriForFile(
                activity, "${activity.packageName}.fileprovider", apk
            )
            activity.startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            )
        } catch (e: Exception) {
            DebugLog.e("MAJ", "installation échouée", e)
            toast(activity, "Installation impossible")
        }
    }

    private fun toast(activity: Activity, msg: String) =
        Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
}