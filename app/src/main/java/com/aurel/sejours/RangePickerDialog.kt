package com.aurel.sejours

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.aurel.sejours.util.Dates
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Sélecteur de période : premier tap = début, second tap = fin
 * (un tap avant le début déplace le début). La plage est surlignée.
 */
object RangePickerDialog {

    private val MOIS = SimpleDateFormat("MMMM yyyy", Locale.FRANCE)
    private val ISO = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE)

    fun show(
        activity: AppCompatActivity,
        titre: String,
        initDebut: String?,
        initFin: String?,
        onResult: (String, String) -> Unit
    ) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_range_picker, null)
        val grid = view.findViewById<GridLayout>(R.id.grid)
        val tvMonth = view.findViewById<TextView>(R.id.tvMonth)
        val tvSelection = view.findViewById<TextView>(R.id.tvSelection)
        val btnPrev = view.findViewById<ImageButton>(R.id.btnPrev)
        val btnNext = view.findViewById<ImageButton>(R.id.btnNext)
        val btnAnnuler = view.findViewById<MaterialButton>(R.id.btnAnnuler)
        val btnValider = view.findViewById<MaterialButton>(R.id.btnValider)

        var debut: Date? = Dates.parse(initDebut)
        var fin: Date? = Dates.parse(initFin)
        val curseur = Calendar.getInstance()
        debut?.let { curseur.time = it }
        val aujourdhui = Calendar.getInstance()

        val densite = activity.resources.displayMetrics.density
        val tailleCell = (42 * densite).toInt()

        fun cellCal(year: Int, month: Int, day: Int): Calendar {
            val c = Calendar.getInstance()
            c.set(year, month, day, 0, 0, 0)
            c.set(Calendar.MILLISECOND, 0)
            return c
        }

        fun lp(): GridLayout.LayoutParams =
            GridLayout.LayoutParams().apply {
                width = tailleCell
                height = tailleCell
                setMargins((2 * densite).toInt(), (2 * densite).toInt(), (2 * densite).toInt(), (2 * densite).toInt())
            }

        fun rebuild() {
            grid.removeAllViews()
            val d0 = debut
            val f0 = fin
            val calDebut = d0?.let { Dates.calOf(it) }
            val calFin = f0?.let { Dates.calOf(it) }

            for (h in listOf("L", "M", "M", "J", "V", "S", "D")) {
                val tv = TextView(activity)
                tv.text = h
                tv.gravity = Gravity.CENTER
                tv.setTextSize(12f)
                tv.setTextColor(Color.GRAY)
                val lph = GridLayout.LayoutParams().apply {
                    width = tailleCell
                    height = tailleCell / 2
                }
                tv.layoutParams = lph
                grid.addView(tv)
            }

            val annee = curseur.get(Calendar.YEAR)
            val mois = curseur.get(Calendar.MONTH)
            val premier = cellCal(annee, mois, 1)
            val offset = (premier.get(Calendar.DAY_OF_WEEK) + 5) % 7
            val nbJours = premier.getActualMaximum(Calendar.DAY_OF_MONTH)

            for (i in 0 until offset) {
                val vide = TextView(activity)
                vide.layoutParams = lp()
                grid.addView(vide)
            }

            for (d in 1..nbJours) {
                val cell = cellCal(annee, mois, d)
                val tv = TextView(activity)
                tv.text = d.toString()
                tv.gravity = Gravity.CENTER
                tv.textSize = 15f
                tv.isClickable = true
                tv.layoutParams = lp()

                val estDebut = calDebut != null && Dates.memeJour(cell, calDebut)
                val estFin = calFin != null && Dates.memeJour(cell, calFin)
                val dansIntervalle = calDebut != null && calFin != null &&
                    !cell.before(calDebut) && !cell.after(calFin)

                when {
                    estDebut || estFin -> {
                        tv.setBackgroundResource(R.drawable.bg_range_end)
                        tv.setTextColor(Color.WHITE)
                        tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    }
                    dansIntervalle -> {
                        tv.setBackgroundResource(R.drawable.bg_range_mid)
                        tv.setTextColor(Color.parseColor("#00382F"))
                    }
                    Dates.memeJour(cell, aujourdhui) -> {
                        tv.setTextColor(Color.parseColor("#00796B"))
                        tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    }
                    else -> tv.setTextColor(Color.DKGRAY)
                }

                tv.setOnClickListener {
                    when {
                        debut == null || fin != null -> {
                            debut = cell.time
                            fin = null
                        }
                        !cell.before(calDebut!!) -> fin = cell.time
                        else -> {
                            debut = cell.time
                            fin = null
                        }
                    }
                    rebuild()
                }
                grid.addView(tv)
            }

            val total = offset + nbJours
            val padding = (7 - total % 7) % 7
            for (i in 0 until padding) {
                val vide = TextView(activity)
                vide.layoutParams = lp()
                grid.addView(vide)
            }

            tvMonth.text = MOIS.format(curseur.time).replaceFirstChar { it.uppercase() }
            when {
                d0 != null && f0 != null -> {
                    val n = Dates.dureeJours(ISO.format(d0), ISO.format(f0))
                    tvSelection.text =
                        "Du ${Dates.court(ISO.format(d0))} au ${Dates.court(ISO.format(f0))} · ${Dates.joursTexte(n)}"
                }
                d0 != null -> tvSelection.text =
                    "Début : ${Dates.court(ISO.format(d0))} — choisissez la fin"
                else -> tvSelection.text = "Choisissez la date de début"
            }
            btnValider.isEnabled = calDebut != null && calFin != null
        }

        btnPrev.setOnClickListener {
            curseur.add(Calendar.MONTH, -1)
            rebuild()
        }
        btnNext.setOnClickListener {
            curseur.add(Calendar.MONTH, +1)
            rebuild()
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(titre)
            .setView(view)
            .create()

        btnAnnuler.setOnClickListener { dialog.dismiss() }
        btnValider.setOnClickListener {
            val d1 = debut
            val d2 = fin
            if (d1 != null && d2 != null) {
                onResult(ISO.format(d1), ISO.format(d2))
                dialog.dismiss()
            }
        }

        rebuild()
        dialog.show()
    }
}