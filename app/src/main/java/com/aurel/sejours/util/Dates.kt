package com.aurel.sejours.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Dates {
    private val ISO = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE)
    private val COURT = SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE)
    private val LONG = SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRANCE)
    private val HEURE = SimpleDateFormat("HH:mm", Locale.FRANCE)

    fun aujourdhui(): String = ISO.format(Date())

    fun parse(iso: String?): Date? {
        if (iso.isNullOrEmpty()) return null
        return try {
            ISO.parse(iso)
        } catch (e: Exception) {
            null
        }
    }

    fun valide(iso: String?): Boolean = parse(iso) != null

    fun court(iso: String?): String? {
        val d = parse(iso) ?: return null
        return COURT.format(d)
    }

    fun longFr(iso: String?): String? {
        val d = parse(iso) ?: return null
        return LONG.format(d)
    }

    fun heureCourante(): String = HEURE.format(Date())

    fun comparer(a: String, b: String): Int {
        val da = parse(a) ?: return 0
        val db = parse(b) ?: return 0
        return da.compareTo(db)
    }

    fun memeJour(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.MONTH) == b.get(Calendar.MONTH) &&
            a.get(Calendar.DAY_OF_MONTH) == b.get(Calendar.DAY_OF_MONTH)

    fun calOf(d: Date): Calendar {
        val c = Calendar.getInstance()
        c.time = d
        return c
    }

    /** Nombre de jours inclusifs entre deux dates ISO (0 si invalide). */
    fun dureeJours(debut: String?, fin: String?): Int {
        val d1 = parse(debut) ?: return 0
        val d2 = parse(fin) ?: return 0
        val diff = (d2.time - d1.time) / 86_400_000L
        return if (diff < 0) 0 else diff.toInt() + 1
    }

    fun joursTexte(n: Int) = "$n jour" + if (n > 1) "s" else ""

    fun ajouterJours(iso: String, n: Int): String {
        val c = Calendar.getInstance()
        c.time = parse(iso) ?: Date()
        c.add(Calendar.DAY_OF_MONTH, n)
        return ISO.format(c.time)
    }

    /** Toutes les dates ISO de [debut] à [fin], incluses. */
    fun plage(debut: String, fin: String): List<String> {
        val out = ArrayList<String>()
        var cur = debut
        var garde = 0
        while (comparer(cur, fin) <= 0 && garde < 400) {
            out.add(cur)
            cur = ajouterJours(cur, 1)
            garde++
        }
        return out
    }

    /** Millisecondes UTC minuit d'une date ISO (format attendu par MaterialDatePicker). */
    fun isoVersUtcMillis(iso: String?): Long {
        val d = parse(iso) ?: return System.currentTimeMillis()
        val local = Calendar.getInstance()
        local.time = d
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        utc.set(
            local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH),
            0, 0, 0
        )
        utc.set(Calendar.MILLISECOND, 0)
        return utc.timeInMillis
    }

    /** Date ISO à partir des millisecondes UTC d'un MaterialDatePicker. */
    fun utcMillisVersIso(millis: Long): String {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        c.timeInMillis = millis
        return String.format(
            Locale.ROOT, "%04d-%02d-%02d",
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
        )
    }
}