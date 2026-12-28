package com.aurel.sejours

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Journal de debug interne : conserve les dernières traces (réseau, erreurs,
 * actions) affichables dans la fenêtre « Journal de debug » du menu principal.
 */
object DebugLog {

    private const val MAX = 3000
    private val lines = ArrayList<String>()
    private val lock = Any()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.FRANCE)
    private var fichier: java.io.File? = null

    /** Ouvre le journal fichier (survit aux relancements) et recharge l'historique. */
    fun init(context: android.content.Context) {
        synchronized(lock) {
            if (fichier != null) return
            val f = java.io.File(context.filesDir, "journal-debug.log")
            fichier = f
            try {
                if (f.exists()) {
                    val tout = f.readLines()
                    if (tout.size > MAX) lines.addAll(tout.takeLast(MAX)) else lines.addAll(tout)
                }
            } catch (ex: Exception) {
                // journal fichier illisible : on repart de zéro
            }
        }
    }

    fun i(tag: String, msg: String) = add("I", tag, msg, null)

    fun e(tag: String, msg: String, t: Throwable? = null) = add("E", tag, msg, t)

    private fun add(level: String, tag: String, msg: String, t: Throwable?) {
        android.util.Log.i("SEJOURS/${tag}", msg)
        synchronized(lock) {
            val sb = StringBuilder()
            sb.append(fmt.format(Date())).append(' ').append(level).append('/')
                .append(tag).append(' ').append(msg)
            if (t != null) {
                sb.append('\n').append(t.javaClass.simpleName).append(": ")
                    .append(t.message?.take(300) ?: "")
                t.stackTrace.take(6).forEach { sb.append('\n').append("  at $it") }
            }
            lines.add(sb.toString())
            while (lines.size > MAX) lines.removeAt(0)
            ecrireFichier(sb.toString())
        }
    }

    /** Écrit la ligne dans le journal fichier (append) : survit aux relancements. */
    private fun ecrireFichier(ligne: String) {
        val f = fichier ?: return
        try {
            f.appendText(ligne + "\n")
        } catch (ex: Exception) {
            // fichier inaccessible : le journal reste en mémoire seulement
        }
    }

    fun text(): String = synchronized(lock) { lines.joinToString("\n") }

    fun clear() {
        synchronized(lock) {
            lines.clear()
            try {
                fichier?.writeText("")
            } catch (ex: Exception) {
                // fichier inaccessible : mémoire vidée quand même
            }
        }
    }
}