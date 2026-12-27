package com.aurel.sejours

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Traduction japonais → français via MyMemory (service gratuit, sans clé),
 * avec cache disque (files/traductions.json) pour ne consommer de quota
 * qu'une seule fois par texte. Les textes non japonais ne sont pas traduits.
 */
object Traduction {

    private val cache = HashMap<String, String>()
    private var charge = false
    private val japonais = Regex("[぀-ヿ一-鿿]")

    fun estJaponais(t: String): Boolean = japonais.containsMatchIn(t)

    private fun synchroniser(ctx: Context) {
        if (charge) return
        charge = true
        try {
            val f = java.io.File(ctx.filesDir, "traductions.json")
            if (f.exists()) {
                val o = JSONObject(f.readText())
                val ks = o.keys()
                while (ks.hasNext()) {
                    val k = ks.next()
                    cache[k] = o.getString(k)
                }
            }
        } catch (e: Exception) {
            DebugLog.e("TRAD", "cache traductions illisible", e)
        }
    }

    private fun sauvegarder(ctx: Context) {
        try {
            val o = JSONObject()
            for ((k, v) in cache) o.put(k, v)
            java.io.File(ctx.filesDir, "traductions.json").writeText(o.toString())
        } catch (e: Exception) {
            DebugLog.e("TRAD", "cache traductions non sauvegardé", e)
        }
    }

    /** Traduit `texte` en français de façon asynchrone ; `cb` reçoit null en cas
     *  d'échec ou de texte non japonais (la ligne reste alors cachée). */
    fun traduire(ctx: Context, texte: String, cb: (String?) -> Unit) {
        synchroniser(ctx)
        val cle = texte
        val deja = cache[cle]
        if (deja != null) {
            cb(deja)
            return
        }
        if (!estJaponais(texte)) {
            cb(null)
            return
        }
        Thread {
            val fr = try {
                val u = URL(
                    "https://api.mymemory.translated.net/get?q=" +
                        URLEncoder.encode(texte, "UTF-8") + "&langpair=JA|FR"
                )
                val c = u.openConnection() as HttpURLConnection
                c.connectTimeout = 12000
                c.readTimeout = 12000
                c.setRequestProperty("User-Agent", "MesSejours/1.0 (application personnelle)")
                val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                o.getJSONObject("responseData").optString("translatedText", "").ifEmpty { null }
            } catch (e: Exception) {
                DebugLog.e("TRAD", "traduction échouée ($texte)", e)
                null
            }
            if (fr != null) {
                cache[cle] = fr
                sauvegarder(ctx)
            }
            Handler(Looper.getMainLooper()).post { cb(fr) }
        }.start()
    }
}