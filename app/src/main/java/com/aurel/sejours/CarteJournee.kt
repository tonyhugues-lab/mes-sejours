package com.aurel.sejours

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.DocumentType
import com.aurel.sejours.data.Etape
import com.aurel.sejours.data.Journee
import com.aurel.sejours.data.Sejour
import com.aurel.sejours.util.Dates
import com.aurel.sejours.util.DistancesPied
import com.aurel.sejours.util.Grappe
import com.aurel.sejours.util.Icons
import com.aurel.sejours.util.disperser
import com.aurel.sejours.util.encodeTrame
import com.aurel.sejours.util.grouper
import com.aurel.sejours.util.segmentsMarche
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.events.MapAdapter
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/**
 * Contrôleur de la carte d'une journée, extrait de [JourneeActivity] :
 * marqueurs (étapes numérotées, trajets, hôtels, départ/arrivée),
 * polylignes des tracés sauvegardés, cadrage automatique, purge des
 * traces orphelines et mise en avant d'un marqueur au clic.
 *
 * Le comportement est strictement celui de l'ancienne [JourneeActivity] ;
 * seule la place change.
 */
class CarteJournee(
    private val map: MapView,
    private val db: Db,
    private val sejourId: Long,
    private val estTrajet: (Etape) -> Boolean
) {

    private companion object {
        /** Zoom à partir duquel les étapes saisies aux coordonnées EXACTEMENT
         *  identiques sont dispersées en éventail au lieu de rester superposées
         *  dans une grappe hexagone. POURQUOI 16 : à ce niveau, l'utilisateur
         *  zoome pour distinguer chaque étape ; en dessous, la vue « quartier »
         *  garde la grappe hexagone, plus lisible. */
        const val SEUIL_DEGROUILLEMENT = 16.0

        /** Zoom à partir duquel le clustering est TOTALEMENT désactivé : tous
         *  les marqueurs sont posés un par un, même proches. POURQUOI 17 : une
         *  cellule de grille de 64 px mesure encore ~29 m au zoom 18, donc
         *  deux points proches mais non identiques (ex. Sensō-ji / Sensō-ji
         *  illuminé, ~3 m) restent dans la même cellule et la bulle hexagonale
         *  subsiste au zoom max. Au-delà du zoom 17, l'utilisateur veut chaque
         *  point, pas une bulle. */
        const val SEUIL_SANS_GRAPPE = 17.0
    }

    private val markers = ArrayList<Marker>()

    // Marqueur d'une étape (par id) + son numéro, pour le mettre en avant au clic.
    private val markerParEtapeId = HashMap<Long, Marker>()
    private val numeroParMarker = HashMap<Marker, Int>()
    // Coordonnée DB (ancre) d'origine de chaque marqueur. La position du
    // marqueur peut être décalée à l'affichage — dispersion des mêmes
    // coordonnées au grand zoom (voir [appliquerGrappes]) — mais l'ancre,
    // elle, reste la vraie coordonnée (tri, titre, prochain recalcul).
    private val ancreParMarker = HashMap<Marker, GeoPoint>()
    private var marqueurMisEnAvant: Marker? = null
    private var cadreFait = false // cadrage auto effectué sur cet écran
    private val traces = ArrayList<Polyline>()
    private val tracesSauv = ArrayList<TraceSauve>()

    // Segments de marche pointillés (bascule du menu ⋮, défaut OFF) :
    // polylignes teal ajoutées avant les marqueurs, jamais persistées.
    private val marches = ArrayList<Polyline>()
    private var segmentsMarchesVisibles = false
    private var dernieresEtapes: List<Etape> = emptyList()
    private var dernierHotelId: Long? = null

    // --- Grappes (clustering par grille pixel, maquette validée) ---
    /** Côté d'une cellule de la grille, en pixels écran (maquette : 64 px). */
    private val celluleGrappePx = 64.0
    /** Marqueurs actuellement posés sur la carte (hors grappes). */
    private val marqueursPoses = ArrayList<Marker>()
    /** Grappes (bulles numérotées) actuellement posées sur la carte. */
    private val grappesPosees = ArrayList<MarqueurGrappe>()
    private val handlerGrappes = Handler(Looper.getMainLooper())
    private var recalculAttendant: Runnable? = null

    /** Recalcule le clustering à chaque changement de zoom ET de décalage,
     *  avec un debounce (~80 ms) pour ne pas recaler à chaque image du
     *  défilement. L'événement n'est pas consommé (retour false). */
    private val ecouteurGrappes = object : MapAdapter() {
        override fun onScroll(event: ScrollEvent): Boolean {
            planifierRecalculGrappes()
            return false
        }

        override fun onZoom(event: ZoomEvent): Boolean {
            planifierRecalculGrappes()
            return false
        }
    }

    init {
        map.addMapListener(ecouteurGrappes)
    }

    private val resources get() = map.context.resources

    /** Un trajet sauvegardé : identifiant, extrémités, géométrie complète. */
    private class TraceSauve(val id: Long, val de: DoubleArray, val arr: DoubleArray, val pts: List<DoubleArray>)

    /** Centre la carte sur le séjour (sinon centre par défaut + zoom 6). */
    fun centrageInitial() {
        val sejour: Sejour? = db.sejour(sejourId)
        if (sejour?.lat != null && sejour.lon != null) {
            map.controller.setCenter(GeoPoint(sejour.lat, sejour.lon))
            map.controller.setZoom(sejour.zoom ?: 6.0)
        } else {
            map.controller.setZoom(6.0)
            map.controller.setCenter(GeoPoint(46.6, 2.4))
        }
    }

    /** Recadre la carte au prochain rafraîchissement (retour d'un ajout). */
    fun recadrer() {
        cadreFait = false
        planifierRecalculGrappes()
    }

    /** Bascule (menu ⋮ de [JourneeActivity]) des segments de marche pointillés
     *  entre étapes consécutives : ajoute ou retire les polylignes des
     *  overlays. Aucune persistance — mémoire de l'Activity, défaut OFF. */
    fun setSegmentsMarchesVisibles(visible: Boolean) {
        segmentsMarchesVisibles = visible
        marches.forEach { map.overlays.remove(it) }
        marches.clear()
        if (visible) tracerSegmentsMarches()
        map.invalidate()
    }

    /** Trace les segments à pied entre les étapes consécutives couvertes par
     *  une distance calculée. Pour chaque segment : la géométrie OSRM réelle
     *  si déjà en cache ([DistancesPied.trameConnue]), sinon une droite — et
     *  la géométrie est demandée en arrière-plan ; au retour (trame non
     *  nulle, bascule toujours active, carte toujours affichée) les segments
     *  sont re-tracés avec le vrai chemin piéton. Les polylignes sont
     *  insérées avant le premier marqueur : ceux-ci restent au-dessus. */
    private fun tracerSegmentsMarches() {
        if (dernieresEtapes.isEmpty()) return
        val overlays = map.overlays
        // Index d'insertion : avant le premier marqueur, sinon en fin de liste.
        var idx = overlays.size
        for (i in overlays.indices) {
            if (overlays[i] is Marker) { idx = i; break }
        }
        // Segments sans géométrie en cache : droites d'abord, puis demandes
        // OSRM APRÈS la boucle (le callback peut riposter de façon synchrone
        // et re-tracer ; il ne doit pas modifier la liste en cours de tracé).
        val aDemander = ArrayList<DemandeTrame>()
        for ((pi, ci) in segmentsMarche(dernieresEtapes, dernierHotelId)) {
            val a = dernieresEtapes[pi]
            val c = dernieresEtapes[ci]
            val al = a.lat!!
            val alo = a.lon!!
            val cl = c.lat!!
            val co = c.lon!!
            val trame = DistancesPied.trameConnue(al, alo, cl, co)
            val pts = if (trame != null && trame.size >= 2) {
                trame.map { GeoPoint(it[0], it[1]) }
            } else {
                aDemander.add(DemandeTrame(al, alo, cl, co, c.id))
                listOf(GeoPoint(al, alo), GeoPoint(cl, co))
            }
            val pl = Polyline(map)
            pl.setPoints(pts)
            pl.color = Color.parseColor("#00897B")
            pl.width = 5f
            pl.paint.pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
            overlays.add(idx, pl)
            idx++
            marches.add(pl)
        }
        for (d in aDemander) demandeTrameSegment(d)
    }

    /** Demande la géométrie OSRM d'un segment ; à l'arrivée, la trame est
     *  persistée sur l'étape d'arrivée (même convention que marche_m, pour
     *  ne pas la re-router à la prochaine ouverture), puis les segments sont
     *  re-tracés seulement si la trame est non nulle, la bascule est toujours
     *  active et la carte affichée (sinon la droite tracée reste en place,
     *  sans boucle). */
    private fun demandeTrameSegment(d: DemandeTrame) {
        DistancesPied.demandeTrame(d.al, d.alo, d.cl, d.co) { trame ->
            if (trame == null) return@demandeTrame
            db.setTrame(d.etapeId, encodeTrame(trame))
            if (!segmentsMarchesVisibles || !map.isShown) return@demandeTrame
            marches.forEach { map.overlays.remove(it) }
            marches.clear()
            tracerSegmentsMarches()
            map.invalidate()
        }
    }

    /** Segment à pied sans géométrie en cache : extrémités + étape arrivée
     *  (pour persister la trame OSRM à son retour). */
    private data class DemandeTrame(
        val al: Double,
        val alo: Double,
        val cl: Double,
        val co: Double,
        val etapeId: Long
    )

    /** Reconstruit marqueurs et polylignes, puis cadre si premier affichage. */
    fun majMarqueurs(journee: Journee, etapes: List<Etape>) {
        markers.forEach { map.overlays.remove(it) }
        markers.clear()
        grappesPosees.forEach { map.overlays.remove(it) }
        grappesPosees.clear()
        marqueursPoses.clear()
        marches.forEach { map.overlays.remove(it) }
        marches.clear()
        markerParEtapeId.clear()
        numeroParMarker.clear()
        ancreParMarker.clear()
        marqueurMisEnAvant = null
        dernieresEtapes = etapes
        dernierHotelId = db.hotelAssocie(sejourId, journee.date)?.id
        val points = ArrayList<GeoPoint>()
        val avecCoord = ArrayList<Pair<Int, Etape>>()
        for ((i, e) in etapes.withIndex())
            if (e.lat != null && e.lon != null) avecCoord.add(i to e)
        var numero = 0
        for ((_, e) in avecCoord) {
            val m = Marker(map)
            // Ancre = coordonnée DB de l'étape. La position affichée pourra être
            // décalée par la dispersion des mêmes coordonnées au grand zoom ;
            // l'ancre, elle, ne bouge pas.
            val ancre = GeoPoint(e.lat!!, e.lon!!)
            m.position = ancre
            if (estTrajet(e)) {
                // Un trajet enregistré n'est pas une étape : pastille transport.
                m.setIcon(iconeEmoji("🚆"))
            } else {
                numero++
                m.setIcon(iconeNumero(numero))
                numeroParMarker[m] = numero
            }
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            m.title = e.lieu?.ifEmpty { null } ?: e.description.ifEmpty { null } ?: "Étape"
            m.snippet = e.heure
            markers.add(m)
            ancreParMarker[m] = ancre
            markerParEtapeId[e.id] = m
            points.add(ancre)
        }
        // Les hôtels du séjour (avec position) apparaissent avec une icône hôtel,
        // seulement si la journée tombe dans leur période de séjour.
        for (d in db.documents(sejourId)) {
            if (d.type == DocumentType.HOTEL &&
                d.lat != null && d.lon != null &&
                (d.date == null || d.date <= journee.date) &&
                (d.dateFin == null || journee.date <= d.dateFin)
            ) {
                val hp = GeoPoint(d.lat, d.lon)
                val m = Marker(map)
                m.position = hp
                m.setIcon(iconeHotel())
                m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                m.title = d.nom
                m.snippet = "Hôtel" + (d.date?.let { " · ${Dates.court(d.date)}" } ?: "")
                markers.add(m)
                ancreParMarker[m] = hp
                points.add(hp)
            }
        }
        val depLat = journee.departLat
        val depLon = journee.departLon
        if (depLat != null && depLon != null) {
            val dp = GeoPoint(depLat, depLon)
            val m = Marker(map)
            m.position = dp
            m.setIcon(Icons.goutte(map.context))
            m.setAnchor(0.5f, Icons.GOUTTE_ANCHOR_Y)
            m.title = "Départ : ${journee.departNom ?: ""}"
            m.snippet = "Point de départ"
            markers.add(m)
            ancreParMarker[m] = dp
            points.add(dp)
        }
        val arrLat = journee.arriveeLat
        val arrLon = journee.arriveeLon
        if (arrLat != null && arrLon != null) {
            val ap = GeoPoint(arrLat, arrLon)
            val m = Marker(map)
            m.position = ap
            m.setIcon(Icons.goutte(map.context))
            m.setAnchor(0.5f, Icons.GOUTTE_ANCHOR_Y)
            m.title = "Arrivée : ${journee.arriveeNom ?: ""}"
            m.snippet = "Point d'arrivée"
            markers.add(m)
            ancreParMarker[m] = ap
            points.add(ap)
        }
        // Tous les trajets sauvegardés (entre étapes, hôtel↔étape, etc.)
        // sont tracés avec leur géométrie réelle ; sans trajet défini, aucun trait.
        traces.forEach { map.overlays.remove(it) }
        traces.clear()
        for (t in tracesSauv) {
            if (t.pts.size < 2) continue
            // Maquette 1 validée 2027-01-02 : trait teal + contour blanc
            // façon Google Maps. LES DEUX polylignes vont dans `traces` :
            // la boucle de retrait au-dessus les enlèvera toutes.
            val (contour, trait) = StyleTrace.ajoute(
                map, t.pts.map { GeoPoint(it[0], it[1]) }, Color.parseColor("#00796B")
            )
            traces.add(contour)
            traces.add(trait)
        }
        // Segments de marche pointillés (s'ils sont activés) : tracés avant
        // les marqueurs pour que ceux-ci restent au-dessus.
        if (segmentsMarchesVisibles) tracerSegmentsMarches()
        // Les marqueurs sont ajoutés APRÈS les polylignes : ils restent
        // au-dessus (ordre conservé). Regroupement en grappes (cellule
        // pixel de 64 px) : groupe de 1 → marqueur inchangé avec sa bulle
        // « étiquette » (le masquage au clic carte vide est géré par
        // MiniCarte.bulleSurClicVide) ; groupe ≥ 2 → bulle numérotée teal.
        appliquerGrappes()
        // Premier affichage (ouverture / changement de journée) : la carte cadre
        // tous les points. Au retour depuis un détail, le zoom de l'utilisateur
        // est conservé.
        if (!cadreFait && points.isNotEmpty()) {
            cadreFait = true
            // Attends la mise en page de la carte (sinon zoom calculé sur
            // une taille 0).
            map.post { cadrerCarte(points) }
        }
    }

    /** Zoome au minimum pour que tous les points tiennent sur la carte (marge incluse). */
    private fun cadrerCarte(points: List<GeoPoint>) {
        val lats = points.map { it.latitude }
        val lons = points.map { it.longitude }
        val minLat = lats.min()
        val maxLat = lats.max()
        val minLon = lons.min()
        val maxLon = lons.max()
        val centre = GeoPoint((minLat + maxLat) / 2, (minLon + maxLon) / 2)
        if (maxLat - minLat < 0.0005 && maxLon - minLon < 0.0005) {
            // Un seul point : zoom quartier.
            map.controller.setCenter(centre)
            map.controller.setZoom(15.0)
            return
        }
        val padLat = (maxLat - minLat) * 0.35 + 0.004
        val padLon = (maxLon - minLon) * 0.35 + 0.004
        map.zoomToBoundingBox(
            BoundingBox(
                (maxLat + padLat).coerceAtMost(90.0),
                (maxLon + padLon).coerceAtMost(180.0),
                (minLat - padLat).coerceAtLeast(-90.0),
                (minLon - padLon).coerceAtLeast(-180.0)
            ),
            true
        )
    }

    // --- Clustering par grille pixel (grappes maison, maquette validée) ---

    /** Recalcul différé (~80 ms) du clustering : le debounce évite de
     *  recalculer à chaque image pendant un défilement ou un zoom animé.
     *  Appelé par [ecouteurGrappes] (zoom ET décalage), [recadrer] et le
     *  repli de [appliquerGrappes] quand la carte n'est pas encore posée. */
    private fun planifierRecalculGrappes() {
        recalculAttendant?.let { handlerGrappes.removeCallbacks(it) }
        val r = Runnable {
            recalculAttendant = null
            // Carte détachée/détruite : on abandonne le reclassement.
            if (map.isAttachedToWindow) appliquerGrappes()
        }
        recalculAttendant = r
        handlerGrappes.postDelayed(r, 80L)
    }

    /** (Re)place marqueurs simples, marqueurs dispersés et grappes sur la
     *  carte, TOUJOURS après les polylignes (ordre conservé) : projection
     *  pixel de chaque point éligible ([map.projection]) depuis son ancre DB,
     *  regroupement par cellule de [celluleGrappePx] px ([grouper]).
     *
     *  Groupe de 1 → le marqueur existant inchangé (bulle « étiquette ») ;
     *  groupe ≥ 2 → bulle numérotée [MarqueurGrappe] (clic = zoom +2, pas de
     *  bulle), posée au-dessus des marqueurs simples comme la maquette.
     *
     *  DISPERSION DES MÊMES COORDONNÉES : deux étapes saisies au point
     *  EXACTEMENT identique (ex. 35.71425/139.7889) projettent au MÊME pixel
     *  à tout zoom — la grille ne dépend que du pixel — donc elles tombent
     *  toujours dans la même cellule et la grappe hexagone ne se résout
     *  jamais, même au zoom max. Au-delà de [SEUIL_DEGROUILLEMENT], ces
     *  marqueurs court-circuitent la grille et sont posés un par un, écartés
     *  sur un cercle ([disperser], rayon 16 dp) ; leur [Marker.position]
     *  porte le point affiché, l'ancre DB restant dans [ancreParMarker] pour
     *  le tri, le titre et le prochain recalcul. En dessous du seuil,
     *  comportement inchangé : tous les marqueurs vont à la grille. Au-delà
     *  de [SEUIL_SANS_GRAPPE] (17), le clustering est carrément désactivé :
     *  tous les marqueurs sont posés un par un (éventail conservé pour les
     *  mêmes-coordonnées), car une cellule de 64 px reste ~29 m au zoom 18.
     *  Le recalcul au zoom est déjà déclenché par [ecouteurGrappes] (debounce),
     *  donc la dispersion se réapplique en franchissant le seuil. */
    private fun appliquerGrappes() {
        grappesPosees.forEach { map.overlays.remove(it) }
        grappesPosees.clear()
        marqueursPoses.forEach { map.overlays.remove(it) }
        marqueursPoses.clear()
        if (markers.isEmpty()) {
            map.invalidate()
            return
        }
        if (map.width <= 0 || map.height <= 0) {
            // Carte pas encore mise en page : projection pixel non fiable.
            // Marqueurs simples d'abord (comportement actuel), reclassement
            // dès que la carte est posée.
            poserMarqueursSimples()
            if (map.isAttachedToWindow) planifierRecalculGrappes()
            return
        }
        val pt = Point()
        // Ancre DB de chaque marqueur : projection et regroupement repartent
        // toujours de là (la position affichée peut avoir été décalée par une
        // dispersion précédente ; l'ancre, elle, ne bouge pas).
        val ancres = ArrayList<GeoPoint>(markers.size)
        for (m in markers) ancres.add(ancreParMarker[m] ?: m.position)

        val dispersion = map.zoomLevelDouble >= SEUIL_DEGROUILLEMENT
        // Décalages de la dispersion : un par marqueur, (0,0) s'il est seul à
        // ses coordonnées. Calculés seulement au grand zoom ; en dessous,
        // tout va à la grille (comportement actuel inchangé).
        val decalages = if (dispersion) {
            val rayonPx = 16.0 * resources.displayMetrics.density.toDouble()
            disperser(ancres.map { it.latitude to it.longitude }, rayonPx)
        } else {
            List(markers.size) { 0.0 to 0.0 }
        }

        // ZOOM TRÈS ÉLEVÉ : clustering désactivé, chaque marqueur posé un par
        // un. POURQUOI : une cellule de grille de 64 px reste ~29 m au zoom 18
        // (1 px ≈ 0,45 m au z18), donc deux points proches mais non identiques
        // (ex. Sensō-ji / Sensō-ji illuminé, ~3 m) tombent dans la MÊME cellule
        // et la bulle hexagonale subsiste au zoom max — or au-delà du zoom 17
        // l'utilisateur veut chaque point, pas une bulle. SEUIL_SANS_GRAPPE
        // (17) > SEUIL_DEGROUILLEMENT (16), donc la dispersion est ici toujours
        // active : les mêmes-coordonnées gardent leur éventail, les autres
        // sont posés à leur ancre (décalage (0,0)).
        val sansGrappe = map.zoomLevelDouble >= SEUIL_SANS_GRAPPE
        if (sansGrappe) {
            for (i in markers.indices) {
                val m = markers[i]
                val ancre = ancres[i]
                val (dx, dy) = decalages[i]
                map.projection.toPixels(ancre, pt)
                val affiche = GeoPoint(0.0, 0.0)
                map.projection.fromPixels(
                    (pt.x + dx).toInt(), (pt.y + dy).toInt(), affiche
                )
                m.position = affiche
                map.overlays.add(MiniCarte.bulleMarker(map, m))
                marqueursPoses.add(m)
            }
            map.invalidate()
            return
        }

        // Séparation : les mêmes-coordonnées (décalage non nul) sont posés un
        // par un à ancre pixel + décalage ; les autres passent par la grille.
        val coords = ArrayList<Pair<Double, Double>>(markers.size)
        val indicesGrille = ArrayList<Int>(markers.size)
        for (i in markers.indices) {
            val m = markers[i]
            val ancre = ancres[i]
            val (dx, dy) = decalages[i]
            if (dispersion && (dx != 0.0 || dy != 0.0)) {
                // Mêmes coordonnées : éventail autour de l'ancre du groupe.
                map.projection.toPixels(ancre, pt)
                val affiche = GeoPoint(0.0, 0.0)
                map.projection.fromPixels(
                    (pt.x + dx).toInt(), (pt.y + dy).toInt(), affiche
                )
                m.position = affiche
                map.overlays.add(MiniCarte.bulleMarker(map, m))
                marqueursPoses.add(m)
            } else {
                // Remise sur l'ancre DB (annule un décalage éventuel d'un
                // recalcul précédent, ex. retour sous le seuil), puis grille.
                m.position = ancre
                map.projection.toPixels(ancre, pt)
                coords.add(pt.x.toDouble() to pt.y.toDouble())
                indicesGrille.add(i)
            }
        }
        val groupes = grouper(coords, celluleGrappePx)
        // Rattachement marqueur → groupe par coordonnée pixel : deux points
        // au pixel identique tombent dans la même cellule, donc dans le
        // même groupe — le rapprochement par valeur est sans ambiguïté.
        val parPixel = HashMap<Pair<Double, Double>, Grappe>()
        for (g in groupes)
            for (p in g.points)
                parPixel[p] = g
        val parGroupe = LinkedHashMap<Grappe, MutableList<Marker>>()
        for (j in coords.indices) {
            val g = parPixel[coords[j]] ?: continue
            parGroupe.getOrPut(g) { mutableListOf() }.add(markers[indicesGrille[j]])
        }
        // Marques simples d'abord…
        for (membres in parGroupe.values)
            if (membres.size == 1) {
                val m = membres[0]
                map.overlays.add(MiniCarte.bulleMarker(map, m))
                marqueursPoses.add(m)
            }
        // …puis les grappes (au-dessus, comme la maquette : bulle > goutte).
        for ((g, membres) in parGroupe) {
            if (membres.size < 2) continue
            val centre = GeoPoint(0.0, 0.0)
            map.projection.fromPixels(
                g.centrePixel.first.toInt(), g.centrePixel.second.toInt(), centre
            )
            val grappe = MarqueurGrappe(
                map, centre, membres.size, membres.mapNotNull { it.title }
            )
            map.overlays.add(grappe)
            grappesPosees.add(grappe)
        }
        map.invalidate()
    }

    /** Pose tous les marqueurs un par un (repli quand la projection n'est
     *  pas encore fiable : carte pas mise en page). */
    private fun poserMarqueursSimples() {
        markers.forEach { m ->
            map.overlays.add(MiniCarte.bulleMarker(map, m))
            marqueursPoses.add(m)
        }
    }

    /** Au clic sur une étape : son marqueur passe au premier plan (au-dessus des
     *  autres) et son numéro s'agrandit pour le repérer. */
    fun mettreEnAvant(e: Etape) {
        val m = markerParEtapeId[e.id] ?: return
        // Rend l'icône normale au marqueur mis en avant précédemment.
        val ancien = marqueurMisEnAvant
        if (ancien != null && ancien !== m) {
            numeroParMarker[ancien]?.let { ancien.setIcon(iconeNumero(it)) }
        }
        // Dessiné en dernier : il passe au-dessus des autres marqueurs.
        // S'il est actuellement regroupé dans une grappe, il n'est pas dans
        // les overlays : on ne fait que grossir son icône ; le prochain
        // recalcul (zoom/décalage) le reposera seul ou groupé.
        if (marqueursPoses.contains(m)) {
            map.overlays.remove(m)
            map.overlays.add(m)
        }
        val num = numeroParMarker[m]
        if (num != null) {
            m.setIcon(iconeNumero(num, grosse = true))
            marqueurMisEnAvant = m
        } else {
            marqueurMisEnAvant = null
        }
    }

    /** Icône ronde teal avec un numéro blanc : marqueur d'étape numéroté
     *  (délègue au helper partagé [Icons]). */
    private fun iconeNumero(n: Int, grosse: Boolean = false): Drawable =
        Icons.numero(map.context, n, grosse)

    /** Icône ronde avec un emoji centré : marqueur hôtel, transport… */
    private fun iconeEmoji(emoji: String): Drawable {
        val d = resources.displayMetrics.density
        val size = (34 * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        c.drawCircle(size / 2f, size / 2f, size / 2f - d, p)
        p.color = Color.parseColor("#00796B")
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2 * d
        c.drawCircle(size / 2f, size / 2f, size / 2f - 2 * d, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.textSize = 17 * d
        val ty = size / 2f - (p.descent() + p.ascent()) / 2
        c.drawText(emoji, size / 2f, ty, p)
        return BitmapDrawable(resources, bmp)
    }

    /** Icône ronde avec le « H » hôtel (maquette 5, helper partagé [Icons]). */
    private fun iconeHotel(): Drawable = Icons.hotel(map.context)

    /** Charge la liste des trajets sauvegardés (format tableau, ou ancien objet unique). */
    fun chargerTrace(json: String?) {
        tracesSauv.clear()
        if (json == null) return
        fun pt(a: JSONArray) = doubleArrayOf(a.getDouble(0), a.getDouble(1))
        fun pts(j: JSONObject): List<DoubleArray> {
            val jp = j.getJSONArray("pts")
            val out = ArrayList<DoubleArray>()
            for (i in 0 until jp.length()) out.add(pt(jp.getJSONArray(i)))
            return out
        }
        try {
            if (json.trim().startsWith("[")) {
                val ja = JSONArray(json)
                for (i in 0 until ja.length()) {
                    val jo = ja.getJSONObject(i)
                    tracesSauv.add(
                        TraceSauve(
                            jo.optLong("id", (i + 1).toLong()),
                            pt(jo.getJSONArray("de")), pt(jo.getJSONArray("arr")), pts(jo)
                        )
                    )
                }
            } else {
                val jo = JSONObject(json)
                tracesSauv.add(
                    TraceSauve(1L, pt(jo.getJSONArray("de")), pt(jo.getJSONArray("arr")), pts(jo))
                )
            }
        } catch (ex: Exception) {
            DebugLog.e("CARTE", "trace illisible", ex)
        }
    }

    /**
     * Supprime les traces orphelines : aucun trajet de la journée ne les
     * référence (par id ou par extrémité). Couvre les annulations de la
     * fenêtre de sélection et les anciens trajets sans traceId.
     */
    fun purgerTracesOrphelines(journeeId: Long, etapes: List<Etape>) {
        if (tracesSauv.isEmpty()) return
        fun egale(t: DoubleArray, lat: Double, lon: Double) =
            Math.abs(t[0] - lat) < 0.0005 && Math.abs(t[1] - lon) < 0.0005
        data class Ref(val id: Long, val de: DoubleArray?, val arr: DoubleArray?)
        val refs = try {
            etapes.filter { estTrajet(it) }.map { e ->
                var id = -1L
                var de: DoubleArray? = null
                var arr: DoubleArray? = null
                val jo = JSONObject(e.trajetJson ?: "{}")
                id = jo.optLong("traceId", -1L)
                fun pt(k: String): DoubleArray? =
                    if (jo.has(k)) {
                        val a = jo.getJSONArray(k)
                        doubleArrayOf(a.getDouble(0), a.getDouble(1))
                    } else null
                de = pt("de"); arr = pt("arr")
                if (arr == null && e.lat != null && e.lon != null) {
                    arr = doubleArrayOf(e.lat, e.lon)
                }
                Ref(id, de, arr)
            }
        } catch (ex: Exception) {
            // trajet_json illisible : on garde toutes les traces par prudence
            DebugLog.e("CARTE", "purge orphelines abandonnée", ex)
            return
        }
        val avant = tracesSauv.size
        tracesSauv.removeAll { t ->
            refs.none { r ->
                (r.id > 0 && r.id == t.id) ||
                    (r.arr != null && (egale(r.arr, t.de[0], t.de[1]) || egale(r.arr, t.arr[0], t.arr[1]))) ||
                    (r.de != null && (egale(r.de, t.de[0], t.de[1]) || egale(r.de, t.arr[0], t.arr[1])))
            }
        }
        if (tracesSauv.size != avant) {
            val n = avant - tracesSauv.size
            DebugLog.i("CARTE", if (n == 1) "1 trace orpheline purgée" else "$n traces orphelines purgées")
            sauvegarderTraces(journeeId)
        }
    }

    private fun sauvegarderTraces(journeeId: Long) {
        val ja = JSONArray()
        for (t in tracesSauv) {
            val jo = JSONObject()
            jo.put("id", t.id)
            jo.put("de", JSONArray().put(t.de[0]).put(t.de[1]))
            jo.put("arr", JSONArray().put(t.arr[0]).put(t.arr[1]))
            val jp = JSONArray()
            for (p in t.pts) jp.put(JSONArray().put(p[0]).put(p[1]))
            jo.put("pts", jp)
            ja.put(jo)
        }
        try {
            db.setTrace(journeeId, ja.toString())
        } catch (ex: Exception) {
            DebugLog.e("CARTE", "sauvegarde trace impossible", ex)
        }
    }
}