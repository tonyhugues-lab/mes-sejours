package com.aurel.sejours

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/**
 * Vues partagées « billet » (maquette 3) et mini-carte osmdroid,
 * réutilisées par le détail de trajet et la fenêtre de sélection.
 */
object BilletViews {

    fun couleurMode(mode: String): Int = when (mode.uppercase()) {
        "WALK" -> 0xFF66BB6A.toInt()
        "SUBWAY", "METRO" -> 0xFF42A5F5.toInt()
        "RAIL", "TRAIN", "HIGH_SPEED_RAIL" -> 0xFF7E57C2.toInt()
        "BUS" -> 0xFFEF6C00.toInt()
        "TRAM" -> 0xFF26A69A.toInt()
        else -> 0xFF78909C.toInt()
    }

    fun iconeMode(mode: String): Int = when (mode.uppercase()) {
        "WALK" -> R.drawable.ic_walk
        "BUS" -> R.drawable.ic_bus
        else -> R.drawable.ic_metro
    }

    fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private fun icone(context: Context, res: Int, tint: Int, tailleDp: Int): ImageView =
        ImageView(context).apply {
            setImageResource(res)
            setColorFilter(tint)
            val s = dp(context, tailleDp)
            layoutParams = LinearLayout.LayoutParams(s, s)
        }

    private fun note(
        context: Context, t: String, size: Float, gras: Boolean, couleur: Int, top: Int = 10
    ): TextView = TextView(context).apply {
        text = t
        textSize = size
        if (gras) setTypeface(typeface, Typeface.BOLD)
        setTextColor(couleur)
        setPadding(0, dp(context, top), 0, 0)
    }

    /** Construit le billet (maquette 3) à partir d'un trajet_json. */
    fun construire(context: Context, j: JSONObject, footer: Boolean = true): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_ticket)
            setPadding(dp(context, 18), dp(context, 16), dp(context, 18), dp(context, 14))
        }
        card.addView(contenu(context, j, footer))
        return card
    }

    /** Contenu du billet sans son décor de carte (réutilisé par le choix des trajets). */
    fun contenu(context: Context, j: JSONObject, footer: Boolean = true): LinearLayout {
        val dureeMin = j.optInt("dureeMin", 0)
        val depart = j.optString("depart", "")
        val arrivee = j.optString("arrivee", "")
        val transfers = j.optInt("transfers", 0)
        val jl = j.optJSONArray("legs") ?: org.json.JSONArray()

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Ligne départ → arrivée avec icônes.
        val pts = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pts.addView(icone(context, R.drawable.ic_pin, 0xFFEF6C00.toInt(), 20))
        pts.addView(TextView(context).apply {
            text = depart.ifEmpty { "Départ" }
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFF4E342E.toInt())
            setPadding(dp(context, 6), 0, dp(context, 6), 0)
        })
        pts.addView(icone(context, R.drawable.ic_arrow, 0xFFEF6C00.toInt(), 16))
        pts.addView(icone(context, R.drawable.ic_flag, 0xFFEF6C00.toInt(), 18))
        pts.addView(TextView(context).apply {
            text = arrivee.ifEmpty { "Arrivée" }
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFF4E342E.toInt())
            setPadding(dp(context, 6), 0, 0, 0)
        })
        col.addView(pts)

        val corr = when {
            transfers == 0 -> "0 correspondance"
            transfers == 1 -> "1 correspondance"
            else -> "$transfers correspondances"
        }
        col.addView(note(
            context,
            "${depart.ifEmpty { "?" }} → ${arrivee.ifEmpty { "?" }} · ≈ $dureeMin min · $corr",
            12.5f, false, 0xFF8D6E63.toInt(), top = 6
        ))

        // Barre segmentée : chaque leg proportionnel à sa durée.
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 10)
            )
            lp.topMargin = dp(context, 14)
            lp.bottomMargin = dp(context, 10)
            layoutParams = lp
        }
        var total = 0
        for (i in 0 until jl.length()) total += jl.optJSONObject(i)?.optInt("dureeMin", 0) ?: 0
        if (total <= 0) total = 1
        for (i in 0 until jl.length()) {
            val leg = jl.getJSONObject(i)
            val w = leg.optInt("dureeMin", 0)
            val v = View(context).apply { setBackgroundColor(couleurMode(leg.optString("mode", ""))) }
            bar.addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, w.toFloat()))
        }
        col.addView(bar)

        // Lignes par leg.
        for (i in 0 until jl.length()) {
            val leg = jl.getJSONObject(i)
            val mode = leg.optString("mode", "")
            val ligne = leg.optString("ligne", "")
            val de = leg.optString("de", "")
            val a = leg.optString("a", "")
            val dmin = leg.optInt("dureeMin", 0)
            val debut = leg.optString("debut", "")
            val fin = leg.optString("fin", "")
            val txt = if (mode == "WALK") "Marche"
            else if (ligne.isNotEmpty()) "$ligne · $de → $a"
            else if (de.isNotEmpty()) "$de → $a"
            else "Trajet"
            val horaires = if (debut.isNotEmpty()) "$debut → $fin" else "$dmin min"
            if (i > 0) col.addView(separateur(context))

            val bloc = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            bloc.addView(ligneTrajet(context, mode, txt, horaires))

            // Ligne de traduction (si le texte est en japonais).
            val tvTrad = note(context, "", 11.5f, false, 0xFF6D4C41.toInt(), top = 2)
            tvTrad.visibility = View.GONE
            bloc.addView(tvTrad)

            // Ligne d'infos : compagnie, nombre d'arrêts, codes des arrêts, direction.
            val nbArr = leg.optInt("nbArrets", 0)
            val codeDe = leg.optString("codeDe", "")
            val codeA = leg.optString("codeA", "")
            val direction = leg.optString("direction", "")
            val info = listOf(
                leg.optString("operateur", ""),
                if (nbArr > 0) (if (nbArr == 1) "1 arrêt" else "$nbArr arrêts") else "",
                if (codeDe.isNotEmpty() && codeA.isNotEmpty()) "$codeDe → $codeA" else "",
                if (direction.isNotEmpty()) "direction $direction" else ""
            ).filter { it.isNotEmpty() }.joinToString(" · ")
            val japInfo = info.isNotEmpty() && Traduction.estJaponais(info)
            val tvInfo = note(
                context, if (japInfo) "" else info, 11.5f, false, 0xFF8D6E63.toInt(), top = 2
            )
            tvInfo.visibility = if (info.isEmpty()) View.GONE else View.VISIBLE
            bloc.addView(tvInfo)
            col.addView(bloc)

            if (mode != "WALK") {
                Traduction.traduire(context, txt) { fr ->
                    if (fr != null) {
                        tvTrad.text = fr
                        tvTrad.visibility = View.VISIBLE
                    }
                }
                if (japInfo) {
                    Traduction.traduire(context, info) { fr ->
                        if (fr != null) tvInfo.text = fr
                    }
                }
            }
        }

        if (footer) {
            col.addView(note(context, "Transitous.org + OpenStreetMap", 11f, false, 0xFFBCAAA4.toInt(), top = 12))
        }
        return col
    }

    private fun ligneTrajet(context: Context, mode: String, txt: String, horaires: String): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 9), 0, dp(context, 9))
        }
        row.addView(icone(context, iconeMode(mode), couleurMode(mode), 16))
        val tvTxt = TextView(context).apply {
            text = txt
            textSize = 13f
            setTextColor(0xFF4E342E.toInt())
            setPadding(dp(context, 10), 0, 0, 0)
        }
        row.addView(tvTxt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(context).apply {
            text = horaires
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFF8D6E63.toInt())
            setPadding(dp(context, 8), 0, 0, 0)
        })
        return row
    }

    private fun separateur(context: Context): View = View(context).apply {
        setBackgroundColor(0xFFFFE0B2.toInt())
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
    }
}

/** Mini-carte osmdroid : tracé + pastilles + zoom après mesure. */
object MiniCarte {

    /** Boutons +/- ronds personnalisés en bas à droite d'une carte osmdroid.
     *  La carte est encaissée dans un FrameLayout : osmdroid traite tout enfant
     *  direct du MapView comme une surcouche géolocalisée (LayoutParams avec
     *  geoPoint nul → NPE à la première mise en page). Renvoie l'enveloppe à
     *  placer dans l'arbre. */
    fun envelopper(
        map: MapView, tailleDp: Float = 40f, margeDp: Float = 12f,
        surPleinEcran: (() -> Unit)? = null
    ): android.widget.FrameLayout {
        val ctx = map.context
        val wrapper = android.widget.FrameLayout(ctx)
        val parent = map.parent as? android.view.ViewGroup
        if (parent != null) {
            val idx = parent.indexOfChild(map)
            wrapper.layoutParams = map.layoutParams
            parent.removeView(map)
            parent.addView(wrapper, idx)
        }
        map.layoutParams = android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT
        )
        wrapper.addView(map)
        wrapper.addView(pileBoutons(ctx, map, tailleDp, margeDp, surPleinEcran))
        return wrapper
    }

    private fun pileBoutons(
        ctx: Context, map: MapView, tailleDp: Float, margeDp: Float,
        surPleinEcran: (() -> Unit)? = null
    ): LinearLayout {
        fun px(v: Float) = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
        val pile = LinearLayout(ctx)
        pile.orientation = LinearLayout.VERTICAL
        val m = px(margeDp)
        pile.layoutParams = android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            setMargins(m, m, m, m)
        }
        val tvPlus = bouton(ctx, "＋", px(tailleDp), 0)
        val tvMoins = bouton(ctx, "－", px(tailleDp), px(6f))
        tvPlus.setOnClickListener { map.controller.zoomIn() }
        tvMoins.setOnClickListener { map.controller.zoomOut() }
        pile.addView(tvPlus)
        pile.addView(tvMoins)
        if (surPleinEcran != null) {
            val tvFs = bouton(ctx, "⛶", px(tailleDp), px(6f))
            tvFs.setOnClickListener { surPleinEcran() }
            pile.addView(tvFs)
        }
        return pile
    }

    /** Ouvre une carte en plein écran (dialogue pleine page) ; l'appelant
     *  redessine les surcouches (tracés, marqueurs) sur la carte fournie. */
    fun pleinEcran(context: Context, titre: String, dessiner: (MapView) -> Unit) {
        val dlg = android.app.Dialog(context)
        val racine = android.widget.FrameLayout(context)
        val map = MapView(context)
        OfflineCarte.brancher(context, map)
        map.setBuiltInZoomControls(false)
        map.setMultiTouchControls(true)
        map.controller.setCenter(GeoPoint(46.6, 2.4))
        map.controller.setZoom(5.0)
        val wrapper = envelopper(map, 34f, 10f)
        racine.addView(
            wrapper,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val d = context.resources.displayMetrics.density
        val fermer = bouton(context, "×", (34 * d).toInt(), 0)
        fermer.layoutParams = android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), 0)
        }
        fermer.setOnClickListener { dlg.dismiss() }
        racine.addView(fermer)
        dlg.setContentView(racine)
        // Fond du window par défaut (9-patch) : inset gris autour de la carte.
        dlg.window?.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
        )
        racine.setBackgroundColor(0xFF101418.toInt())
        dlg.window?.setLayout(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT
        )
        dlg.setOnDismissListener {
            map.onPause()
            map.onDetach()
        }
        dlg.show()
        map.onResume()
        dessiner(map)
        DebugLog.i("CARTE", "plein écran « $titre » ouvert")
    }

    private fun bouton(ctx: Context, texte: String, taille: Int, margeHaut: Int): TextView =
        TextView(ctx).apply {
            text = texte
            setBackgroundResource(R.drawable.bg_zoom_btn)
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(taille, taille).apply {
                if (margeHaut > 0) topMargin = margeHaut
            }
        }

    /** Mini-carte encaissée dans son enveloppe : (conteneur à placer, carte). */
    fun nouvelle(
        context: Context, hauteurDp: Int, surPleinEcran: (() -> Unit)? = null
    ): Pair<android.widget.FrameLayout, MapView> {
        val m = MapView(context)
        OfflineCarte.brancher(context, m)
        m.setBuiltInZoomControls(false) // boutons personnalisés ci-dessous
        // Zoom au pincement même quand la carte est dans un défilement.
        m.setMultiTouchControls(true)
        // Centre immédiat : osmdroid se met en page avant tout cadrage ultérieur.
        m.controller.setCenter(GeoPoint(46.6, 2.4))
        m.controller.setZoom(5.0)
        m.setOnTouchListener { v, _ ->
            (v.parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(true)
            false
        }
        val wrapper = envelopper(m, 28f, 6f, surPleinEcran)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, BilletViews.dp(context, hauteurDp)
        )
        lp.topMargin = BilletViews.dp(context, 10)
        wrapper.layoutParams = lp
        return wrapper to m
    }

    fun pastille(map: MapView, g: GeoPoint): Marker {
        val s = BilletViews.dp(map.context, 26)
        val fond = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF00796B.toInt())
            setStroke(BilletViews.dp(map.context, 2), 0xFFFFFFFF.toInt())
            setSize(s, s) // sans taille intrinsèque, osmdroid ne dessine pas l'icône
        }
        return Marker(map).apply {
            setPosition(g)
            setIcon(fond)
        }
    }

    /** Pastille numérotée (numéro d'étape du trajet sur la carte). */
    fun pastilleNumero(map: MapView, g: GeoPoint, num: Int, couleur: Int): Marker {
        val s = BilletViews.dp(map.context, 26)
        return Marker(map).apply {
            setPosition(g)
            setIcon(NumIcon(num, couleur, s))
        }
    }

    /** Icône ronde avec emoji centré (hôtel, transport…) — comme la carte journée. */
    fun iconeEmoji(context: android.content.Context, emoji: String): android.graphics.drawable.Drawable {
        val d = context.resources.displayMetrics.density
        val size = (34 * d).toInt()
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(size / 2f, size / 2f, size / 2f - d, p)
        p.color = 0xFF00796B.toInt()
        p.style = android.graphics.Paint.Style.STROKE
        p.strokeWidth = 2 * d
        c.drawCircle(size / 2f, size / 2f, size / 2f - 2 * d, p)
        p.style = android.graphics.Paint.Style.FILL
        p.textAlign = android.graphics.Paint.Align.CENTER
        p.textSize = 17 * d
        val ty = size / 2f - (p.descent() + p.ascent()) / 2
        c.drawText(emoji, size / 2f, ty, p)
        return android.graphics.drawable.BitmapDrawable(context.resources, bmp)
    }

    /** Trace la polyligne puis les marqueurs (au-dessus). */
    fun tracer(map: MapView, geo: List<GeoPoint>, de: GeoPoint?, arr: GeoPoint?) {
        if (geo.size < 2) return
        val pl = Polyline()
        pl.setPoints(geo)
        pl.outlinePaint.color = 0xFF1976D2.toInt()
        pl.outlinePaint.strokeWidth = 8f
        map.overlays.add(pl)
        de?.let { map.overlays.add(pastille(map, it)) }
        if (arr != null && arr != de) map.overlays.add(pastille(map, arr))
    }

    /** Zoome sur le tracé dès que la carte a une taille réelle. */
    fun zoomApresMesure(map: MapView, geo: List<GeoPoint>) {
        map.viewTreeObserver.addOnGlobalLayoutListener(
            object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    map.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    try {
                        val lats = geo.map { it.latitude }
                        val lons = geo.map { it.longitude }
                        // BoundingBox(latNorth, lonEast, latSouth, lonWest) — vérifié par test.
                        val bb = BoundingBox(
                            lats.max() + 0.002, lons.max() + 0.002,
                            lats.min() - 0.002, lons.min() - 0.002
                        )
                        map.zoomToBoundingBox(bb, false)
                    } catch (ex: Exception) {
                        map.controller.setCenter(geo[0])
                        map.controller.setZoom(14.0)
                    }
                }
            })
    }

    fun centreApresMesure(map: MapView, g: GeoPoint) {
        map.viewTreeObserver.addOnGlobalLayoutListener(
            object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    map.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    map.controller.setCenter(g)
                    map.controller.setZoom(14.0)
                }
            })
    }
}

/** Icône ronde colorée avec un numéro au centre. */
private class NumIcon(
    private val num: Int, private val couleur: Int, private val taillePx: Int
) : android.graphics.drawable.Drawable() {
    override fun draw(canvas: android.graphics.Canvas) {
        val b = bounds
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val epaisseur = taillePx / 11f
        paint.color = couleur
        canvas.drawCircle(cx, cy, taillePx / 2f, paint)
        paint.color = 0xFFFFFFFF.toInt()
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = epaisseur
        canvas.drawCircle(cx, cy, (taillePx - epaisseur) / 2f, paint)
        paint.style = android.graphics.Paint.Style.FILL
        paint.textSize = taillePx * 0.52f
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        val fm = paint.fontMetrics
        canvas.drawText(num.toString(), cx, cy - (fm.ascent + fm.descent) / 2f, paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
}