package com.aurel.sejours.util

import java.util.Locale

/** Persistance de la géométrie piétonne (etapes.trame_json) : JSON compact
 *  d'une liste de couples [lat, lon] en doubles arrondis à 6 décimales
 *  (~10 cm), ex. « [[48.8566,2.3522],[48.86,2.35]] ». Encodage et décodage
 *  volontairement simples (JVM pur, sans org.json) : le format est écrit par
 *  [encodeTrame] et relu par [decodeTrame] ; toute chaîne illisible décode à
 *  null. */

/** Regex d'un couple [lat,lon] : nombre décimal, signe et décimales compris. */
private val PAIRE_TRAME = Regex("""\[\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*\]""")

/** Encode une trame (couples [lat, lon]) en JSON compact arrondi à 6
 *  décimales ; null si la trame est absente ou vide. */
fun encodeTrame(trame: List<DoubleArray>?): String? {
    if (trame == null || trame.isEmpty()) return null
    val sb = StringBuilder(trame.size * 20 + 2)
    sb.append('[')
    for ((i, p) in trame.withIndex()) {
        if (i > 0) sb.append(',')
        sb.append('[').append(fmt(p[0])).append(',').append(fmt(p[1])).append(']')
    }
    sb.append(']')
    return sb.toString()
}

/** Décode un JSON de trame ; null si absent, illisible ou vide. */
fun decodeTrame(json: String?): List<DoubleArray>? {
    val s = json?.trim() ?: return null
    if (!s.startsWith("[") || !s.endsWith("]")) return null
    val out = ArrayList<DoubleArray>()
    for (m in PAIRE_TRAME.findAll(s)) {
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        out.add(doubleArrayOf(lat, lon))
    }
    if (out.isEmpty()) return null
    return out
}

/** Coordonnée arrondie à 6 décimales, sans zéros ni point inutile. */
private fun fmt(v: Double): String {
    val s = String.format(Locale.US, "%.6f", v).trimEnd('0')
    return if (s.endsWith(".")) s.dropLast(1) else s
}