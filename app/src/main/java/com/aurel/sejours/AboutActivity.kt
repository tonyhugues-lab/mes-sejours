package com.aurel.sejours

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.aurel.sejours.data.Db
import com.aurel.sejours.databinding.ActivityAboutBinding

/** Écran « À propos » : numéro de version, volumes en base et permissions accordées à l'app. */
class AboutActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        rafraichir()
    }

    private fun rafraichir() {
        val pm = packageManager
        val info = pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION") info.versionCode.toLong()
        }
        val sb = StringBuilder()
        sb.appendLine("Mes Séjours")
        sb.appendLine("Version ${info.versionName} (code $code)")
        sb.appendLine(volumesEnBase())
        sb.appendLine()
        sb.appendLine("Permissions :")
        val libelles = mapOf(
            Manifest.permission.INTERNET to "Accès internet",
            Manifest.permission.ACCESS_NETWORK_STATE to "État du réseau",
            Manifest.permission.REQUEST_INSTALL_PACKAGES to "Installer des applications (mise à jour)",
            Manifest.permission.READ_MEDIA_IMAGES to "Photos et vidéos",
            Manifest.permission.ACCESS_MEDIA_LOCATION to "Localisation des photos (GPS EXIF)",
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED to "Sélection de photos (accès partiel)",
            Manifest.permission.READ_EXTERNAL_STORAGE to "Photos et médias (stockage legacy)",
        )
        for (perm in info.requestedPermissions ?: emptyArray()) {
            if (perm.startsWith(packageName)) continue // permission interne (AppCompat)
            val libelle = libelles[perm] ?: perm
            val etat = when {
                perm == Manifest.permission.REQUEST_INSTALL_PACKAGES ->
                    if (Build.VERSION.SDK_INT < 26) "accordée (système)"
                    else if (pm.canRequestPackageInstalls()) "accordée"
                    else "non accordée (spécial : « installer des apps inconnues »)"
                estDangereuse(perm) ->
                    if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) "accordée" else "non accordée"
                else -> "accordée (système)"
            }
            sb.appendLine("• $libelle — $etat")
        }
        binding.tvAbout.text = sb.toString()
    }

    /** Ligne « En base : … » avec les volumes des tables de données,
     *  pluriels français calculés (1 séjour / 2 séjours, 1 journée / 2 journées…).
     *  Les photos de la galerie ne sont jamais stockées en base (MediaStore) :
     *  elles ne sont donc pas comptées ici. */
    private fun volumesEnBase(): String {
        val db = Db.of(this)
        val libelles = mapOf(
            "sejours" to arrayOf("séjour", "séjours"),
            "journees" to arrayOf("journée", "journées"),
            "etapes" to arrayOf("étape", "étapes"),
            "documents" to arrayOf("document", "documents"),
        )
        val parties = ArrayList<String>()
        for ((table, n) in db.volumes()) {
            val (singulier, pluriel) = libelles[table] ?: continue
            val mot = if (n > 1) pluriel else singulier
            parties.add("$n $mot")
        }
        return "En base : " + parties.joinToString(" · ")
    }

    private fun estDangereuse(perm: String): Boolean = try {
        val pi = packageManager.getPermissionInfo(perm, 0)
        (pi.protectionLevel and android.content.pm.PermissionInfo.PROTECTION_MASK_BASE) == android.content.pm.PermissionInfo.PROTECTION_DANGEROUS
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}