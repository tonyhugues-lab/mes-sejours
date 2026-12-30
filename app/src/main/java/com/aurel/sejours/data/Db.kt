package com.aurel.sejours.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.aurel.sejours.DebugLog

private const val ETAPE_SELECT =
    "SELECT e.id, e.journee_id, e.heure, e.lieu, e.description, e.lat, e.lon, e.document_id, d.nom, " +
        "e.heure_fin, e.rang, e.ordre, e.trajet_json, e.lien, e.marche_m, e.trame_json " +
        "FROM etapes e LEFT JOIN documents d ON e.document_id = d.id "

class Db(context: Context) : SQLiteOpenHelper(context.applicationContext, "sejours.db", null, 15) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE sejours (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "nom TEXT NOT NULL, date_debut TEXT NOT NULL, date_fin TEXT NOT NULL, " +
                "pays TEXT, lat REAL, lon REAL, zoom REAL, couverture TEXT)"
        )
        db.execSQL(
            "CREATE TABLE journees (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "sejour_id INTEGER NOT NULL, nom TEXT, date TEXT NOT NULL, " +
                "depart_nom TEXT, depart_lat REAL, depart_lon REAL, " +
                "arrivee_nom TEXT, arrivee_lat REAL, arrivee_lon REAL, " +
                "couverture TEXT, trace_json TEXT)"
        )
        db.execSQL(
            "CREATE TABLE documents (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "sejour_id INTEGER NOT NULL, nom TEXT NOT NULL, type TEXT NOT NULL, " +
                "date TEXT, heure TEXT, fichier TEXT, notes TEXT, lat REAL, lon REAL, " +
                "date_fin TEXT, heure_fin TEXT)"
        )
        db.execSQL(
            "CREATE TABLE etapes (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "journee_id INTEGER NOT NULL, heure TEXT, lieu TEXT, description TEXT, " +
                "lat REAL, lon REAL, document_id INTEGER, heure_fin TEXT, rang REAL, ordre REAL, " +
                "trajet_json TEXT, lien TEXT, marche_m REAL, trame_json TEXT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v2 : pays + coordonnées par défaut pour les cartes
            val cols = listOf("pays TEXT", "lat REAL", "lon REAL", "zoom REAL")
            for (c in cols) {
                try {
                    db.execSQL("ALTER TABLE sejours ADD COLUMN $c")
                } catch (e: Exception) {
                    // colonne déjà présente
                }
            }
        }
        if (oldVersion < 3) {
            // v3 : GPS des documents + point de départ des journées
            for (c in listOf("lat REAL", "lon REAL")) {
                try {
                    db.execSQL("ALTER TABLE documents ADD COLUMN $c")
                } catch (e: Exception) {
                }
            }
            for (c in listOf("depart_nom TEXT", "depart_lat REAL", "depart_lon REAL")) {
                try {
                    db.execSQL("ALTER TABLE journees ADD COLUMN $c")
                } catch (e: Exception) {
                }
            }
        }
        if (oldVersion < 4) {
            // v4 : date et heure de fin pour les documents (hôtel)
            for (c in listOf("date_fin TEXT", "heure_fin TEXT")) {
                try {
                    db.execSQL("ALTER TABLE documents ADD COLUMN $c")
                } catch (e: Exception) {
                }
            }
        }
        if (oldVersion < 5) {
            // v5 : point d'arrivée de la journée
            for (c in listOf("arrivee_nom TEXT", "arrivee_lat REAL", "arrivee_lon REAL")) {
                try {
                    db.execSQL("ALTER TABLE journees ADD COLUMN $c")
                } catch (e: Exception) {
                }
            }
        }
        if (oldVersion < 6) {
            // v6 : heure de fin optionnelle + rang (placement des trajets)
            for (c in listOf("heure_fin TEXT", "rang REAL")) {
                try {
                    db.execSQL("ALTER TABLE etapes ADD COLUMN $c")
                } catch (e: Exception) {
                }
            }
        }
        if (oldVersion < 7) {
            // v7 : ordre d'insertion (la liste suit l'ordre du voyage, pas l'heure)
            try {
                db.execSQL("ALTER TABLE etapes ADD COLUMN ordre REAL")
                db.execSQL("UPDATE etapes SET ordre = id")
            } catch (e: Exception) {
            }
        }
        if (oldVersion < 8) {
            // v8 : image de couverture de la journée
            try {
                db.execSQL("ALTER TABLE journees ADD COLUMN couverture TEXT")
            } catch (e: Exception) {
            }
        }
        if (oldVersion < 9) {
            // v9 : détail complet du trajet enregistré comme étape
            try {
                db.execSQL("ALTER TABLE etapes ADD COLUMN trajet_json TEXT")
            } catch (e: Exception) {
            }
        }
        if (oldVersion < 10) {
            // v10 : géométrie du dernier trajet calculé (trace sur la carte)
            try {
                db.execSQL("ALTER TABLE journees ADD COLUMN trace_json TEXT")
            } catch (e: Exception) {
            }
        }
        if (oldVersion < 11) {
            // v11 : image de couverture du séjour (carte de la liste)
            try {
                db.execSQL("ALTER TABLE sejours ADD COLUMN couverture TEXT")
            } catch (e: Exception) {
            }
        }
        if (oldVersion < 12) {
            // v12 : lien web optionnel sur une étape (bouton « Lien » de la carte)
            try {
                db.execSQL("ALTER TABLE etapes ADD COLUMN lien TEXT")
            } catch (e: Exception) {
            }
        }
        if (oldVersion < 13) {
            // v13 : distance à pied (km) depuis l'étape précédente, mémorisée
            try {
                db.execSQL("ALTER TABLE etapes ADD COLUMN marche_m REAL")
            } catch (e: Exception) {
            }
        }
        if (oldVersion < 14) {
            // v14 : géométrie OSRM du segment à pied (trame), évite de
            // re-router un segment déjà calculé à l'ouverture
            try {
                db.execSQL("ALTER TABLE etapes ADD COLUMN trame_json TEXT")
            } catch (e: Exception) {
            }
        }
        if (oldVersion < 15) {
            // v15 : « Si un pays est choisi dans la définition du séjour, alors
            // les cartes doivent être positionnées sur ce pays par défaut » :
            // les séjours importés (JSON) ou enregistrés avant la v2 peuvent
            // avoir un pays connu mais lat/lon/zoom absents. Backfill : pour
            // chaque séjour sans coordonnées, on dérive lat/lon/zoom du pays
            // via ListePays afin que CarteJournee et MapPicker se centrent
            // d'eux-mêmes sur ce pays au lieu du défaut France.
            db.rawQuery(
                "SELECT id, pays FROM sejours WHERE pays IS NOT NULL AND lat IS NULL", null
            ).use { c ->
                val aMettre = ArrayList<Pair<Long, Pays>>()
                while (c.moveToNext()) {
                    val p = ListePays.parNom(c.getString(1)) ?: continue
                    aMettre.add(c.getLong(0) to p)
                }
                for ((id, p) in aMettre) {
                    db.execSQL(
                        "UPDATE sejours SET lat = ?, lon = ?, zoom = ? WHERE id = ?",
                        arrayOf(p.lat, p.lon, p.zoom, id)
                    )
                }
            }
        }
    }

    private inline fun <T> Cursor.useCursor(block: (Cursor) -> T): T {
        try {
            return block(this)
        } finally {
            close()
        }
    }

    // ---------- Séjours ----------

    /**
     * Dérive les coordonnées du centre de la carte depuis le pays du séjour
     * ([ListePays]) : si le pays est connu, chaque coordonnée absente
     * (lat, lon, zoom) est remplacée par celle du pays — ainsi les cartes du
     * séjour se positionnent par défaut sur ce pays (demande utilisateur),
     * y compris pour les séjours importés depuis un JSON sans coordonnées.
     * Si le pays est un texte libre inconnu, les valeurs passées sont
     * conservées telles quelles (null compris : updateSejour efface alors
     * d'anciennes coordonnées qui ne correspondent plus au pays).
     */
    private fun coordsSejour(
        pays: String?, lat: Double?, lon: Double?, zoom: Double?
    ): Triple<Double?, Double?, Double?> {
        val p = ListePays.parNom(pays) ?: return Triple(lat, lon, zoom)
        return Triple(lat ?: p.lat, lon ?: p.lon, zoom ?: p.zoom)
    }

    fun insertSejour(
        nom: String, dateDebut: String, dateFin: String,
        pays: String?, lat: Double?, lon: Double?, zoom: Double?,
        couverture: String? = null
    ): Long {
        val (latF, lonF, zoomF) = coordsSejour(pays, lat, lon, zoom)
        return writableDatabase.insert("sejours", null, ContentValues().apply {
            put("nom", nom)
            put("date_debut", dateDebut)
            put("date_fin", dateFin)
            put("pays", pays)
            if (latF != null) put("lat", latF) else putNull("lat")
            if (lonF != null) put("lon", lonF) else putNull("lon")
            if (zoomF != null) put("zoom", zoomF) else putNull("zoom")
            put("couverture", couverture)
        })
    }

    fun updateSejour(
        id: Long, nom: String, dateDebut: String, dateFin: String,
        pays: String?, lat: Double?, lon: Double?, zoom: Double?,
        couverture: String? = null
    ) {
        val (latF, lonF, zoomF) = coordsSejour(pays, lat, lon, zoom)
        writableDatabase.update("sejours", ContentValues().apply {
            put("nom", nom)
            put("date_debut", dateDebut)
            put("date_fin", dateFin)
            put("pays", pays)
            if (latF != null) put("lat", latF) else putNull("lat")
            if (lonF != null) put("lon", lonF) else putNull("lon")
            if (zoomF != null) put("zoom", zoomF) else putNull("zoom")
            put("couverture", couverture)
        }, "id = ?", arrayOf(id.toString()))
    }

    fun deleteSejour(id: Long) {
        val db = writableDatabase
        db.delete("etapes", "journee_id IN (SELECT id FROM journees WHERE sejour_id = ?)", arrayOf(id.toString()))
        db.delete("documents", "sejour_id = ?", arrayOf(id.toString()))
        db.delete("journees", "sejour_id = ?", arrayOf(id.toString()))
        db.delete("sejours", "id = ?", arrayOf(id.toString()))
    }

    private fun curseurSejour(c: Cursor) = Sejour(
        c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
        c.getString(4),
        if (c.isNull(5)) null else c.getDouble(5),
        if (c.isNull(6)) null else c.getDouble(6),
        if (c.isNull(7)) null else c.getDouble(7),
        if (c.columnCount > 8 && !c.isNull(8)) c.getString(8) else null
    )

    fun sejours(): List<Sejour> {
        val out = ArrayList<Sejour>()
        readableDatabase.query("sejours", null, null, null, null, null, "date_debut").useCursor { c ->
            while (c.moveToNext()) {
                out.add(curseurSejour(c))
            }
        }
        return out
    }

    fun sejour(id: Long): Sejour? {
        readableDatabase.query("sejours", null, "id = ?", arrayOf(id.toString()), null, null, null).useCursor { c ->
            return if (c.moveToFirst()) curseurSejour(c) else null
        }
    }

    fun nbDocuments(sejourId: Long): Long = compter("documents", "sejour_id", sejourId)
    fun nbJournees(sejourId: Long): Long = compter("journees", "sejour_id", sejourId)
    fun nbEtapes(journeeId: Long): Long = compter("etapes", "journee_id", journeeId)

    /** Étapes « visibles » sur la carte journée : les étapes de trajet
     *  (trajet_json ou description ≈) et les étapes liée à l'hôtel du
     *  séjour ne sont pas comptées. */
    fun nbEtapesVisibles(journeeId: Long, sejourId: Long, date: String): Int {
        val hotel = hotelAssocie(sejourId, date)
        return etapes(journeeId).count { e ->
            val trajet = e.trajetJson != null || e.description.startsWith("≈")
            !trajet && (hotel == null || e.documentId != hotel.id)
        }
    }

    private fun compter(table: String, colonne: String, id: Long): Long {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $table WHERE $colonne = ?", arrayOf(id.toString()))
            .useCursor { c -> return if (c.moveToFirst()) c.getLong(0) else 0 }
    }

    // ---------- Volumes en base (page « À propos ») ----------

    /** Nombre de lignes d'une table de données (COUNT simple, thread appelant). */
    fun nbLignes(table: String): Long =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null)
            .useCursor { c -> return if (c.moveToFirst()) c.getLong(0) else 0 }

    /** Volumes des tables de données : (nom de table, nombre de lignes).
     *  Les photos de la galerie ne sont jamais stockées en base (voir Galerie),
     *  elles ne figurent donc pas ici. */
    fun volumes(): List<Pair<String, Long>> = listOf(
        "sejours" to nbLignes("sejours"),
        "journees" to nbLignes("journees"),
        "etapes" to nbLignes("etapes"),
        "documents" to nbLignes("documents"),
    )

    // ---------- Documents ----------

    private fun curseurDocument(c: Cursor) = DocumentItem(
        c.getLong(0), c.getLong(1), c.getString(2), DocumentType.fromName(c.getString(3)),
        c.getString(4), c.getString(5), c.getString(6), c.getString(7),
        if (c.isNull(8)) null else c.getDouble(8),
        if (c.isNull(9)) null else c.getDouble(9),
        c.getString(10), c.getString(11)
    )

    fun documents(sejourId: Long): List<DocumentItem> {
        val out = ArrayList<DocumentItem>()
        readableDatabase.query(
            "documents", null, "sejour_id = ?", arrayOf(sejourId.toString()),
            null, null, "(date IS NULL), date, (heure IS NULL), heure"
        ).useCursor { c ->
            while (c.moveToNext()) out.add(curseurDocument(c))
        }
        return out
    }

    fun document(id: Long): DocumentItem? {
        readableDatabase.query("documents", null, "id = ?", arrayOf(id.toString()), null, null, null)
            .useCursor { c -> return if (c.moveToFirst()) curseurDocument(c) else null }
    }

    fun insertDocument(
        sejourId: Long, nom: String, type: DocumentType,
        date: String?, heure: String?, fichier: String?, notes: String?,
        lat: Double?, lon: Double?, dateFin: String?, heureFin: String?
    ): Long = writableDatabase.insert("documents", null, ContentValues().apply {
        put("sejour_id", sejourId)
        put("nom", nom)
        put("type", type.name)
        put("date", date)
        put("heure", heure)
        put("fichier", fichier)
        put("notes", notes)
        if (lat != null) put("lat", lat) else putNull("lat")
        if (lon != null) put("lon", lon) else putNull("lon")
        put("date_fin", dateFin)
        put("heure_fin", heureFin)
    })

    fun updateDocument(
        id: Long, nom: String, type: DocumentType,
        date: String?, heure: String?, fichier: String?, notes: String?,
        lat: Double?, lon: Double?, dateFin: String?, heureFin: String?
    ) {
        writableDatabase.update("documents", ContentValues().apply {
            put("nom", nom)
            put("type", type.name)
            put("date", date)
            put("heure", heure)
            put("fichier", fichier)
            put("notes", notes)
            if (lat != null) put("lat", lat) else putNull("lat")
            if (lon != null) put("lon", lon) else putNull("lon")
            put("date_fin", dateFin)
            put("heure_fin", heureFin)
        }, "id = ?", arrayOf(id.toString()))
    }

    fun deleteDocument(id: Long) {
        writableDatabase.update(
            "etapes", ContentValues().apply { putNull("document_id") },
            "document_id = ?", arrayOf(id.toString())
        )
        writableDatabase.delete("documents", "id = ?", arrayOf(id.toString()))
    }

    // ---------- Journées ----------

    private fun curseurJournee(c: Cursor) = Journee(
        c.getLong(0), c.getLong(1), c.getString(3), c.getString(2),
        c.getString(4),
        if (c.isNull(5)) null else c.getDouble(5),
        if (c.isNull(6)) null else c.getDouble(6),
        c.getString(7),
        if (c.isNull(8)) null else c.getDouble(8),
        if (c.isNull(9)) null else c.getDouble(9),
        c.getString(10),
        if (c.columnCount > 11 && !c.isNull(11)) c.getString(11) else null
    )

    fun journees(sejourId: Long): List<Journee> {
        val out = ArrayList<Journee>()
        readableDatabase.query("journees", null, "sejour_id = ?", arrayOf(sejourId.toString()), null, null, "date")
            .useCursor { c ->
                while (c.moveToNext()) out.add(curseurJournee(c))
            }
        return out
    }

    fun journee(id: Long): Journee? {
        readableDatabase.query("journees", null, "id = ?", arrayOf(id.toString()), null, null, null)
            .useCursor { c -> return if (c.moveToFirst()) curseurJournee(c) else null }
    }

    fun insertJournee(
        sejourId: Long, date: String, nom: String?,
        departNom: String?, departLat: Double?, departLon: Double?,
        arriveeNom: String?, arriveeLat: Double?, arriveeLon: Double?,
        couverture: String? = null, traceJson: String? = null
    ): Long =
        writableDatabase.insert("journees", null, ContentValues().apply {
            put("sejour_id", sejourId)
            put("nom", nom)
            put("date", date)
            put("depart_nom", departNom)
            if (departLat != null) put("depart_lat", departLat) else putNull("depart_lat")
            if (departLon != null) put("depart_lon", departLon) else putNull("depart_lon")
            put("arrivee_nom", arriveeNom)
            if (arriveeLat != null) put("arrivee_lat", arriveeLat) else putNull("arrivee_lat")
            if (arriveeLon != null) put("arrivee_lon", arriveeLon) else putNull("arrivee_lon")
            put("couverture", couverture)
            put("trace_json", traceJson)
        })

    fun updateJournee(
        id: Long, date: String, nom: String?,
        departNom: String?, departLat: Double?, departLon: Double?,
        arriveeNom: String?, arriveeLat: Double?, arriveeLon: Double?,
        couverture: String? = null, traceJson: String? = null
    ) {
        writableDatabase.update("journees", ContentValues().apply {
            put("nom", nom)
            put("date", date)
            put("depart_nom", departNom)
            if (departLat != null) put("depart_lat", departLat) else putNull("depart_lat")
            if (departLon != null) put("depart_lon", departLon) else putNull("depart_lon")
            put("arrivee_nom", arriveeNom)
            if (arriveeLat != null) put("arrivee_lat", arriveeLat) else putNull("arrivee_lat")
            if (arriveeLon != null) put("arrivee_lon", arriveeLon) else putNull("arrivee_lon")
            put("couverture", couverture)
            if (traceJson != null) put("trace_json", traceJson)
        }, "id = ?", arrayOf(id.toString()))
    }

    /** Sauve (ou efface) la géométrie du dernier trajet calculé de la journée. */
    fun setTrace(journeeId: Long, traceJson: String?) {
        writableDatabase.update("journees", ContentValues().apply {
            if (traceJson != null) put("trace_json", traceJson) else putNull("trace_json")
        }, "id = ?", arrayOf(journeeId.toString()))
    }

    /**
     * Mémorise la géométrie d'un trajet CHOISI dans journees.trace_json
     * (remplace le même couple de points). Retourne l'identifiant du tracé.
     */
    fun memoriserTrace(
        journeeId: Long, deLat: Double, deLon: Double,
        arrLat: Double, arrLon: Double, pts: List<DoubleArray>
    ): Long {
        val j = journee(journeeId) ?: return -1L
        val ja = org.json.JSONArray()
        try {
            if (j.traceJson != null) {
                val parsed = org.json.JSONArray(j.traceJson)
                for (i in 0 until parsed.length()) ja.put(parsed.getJSONObject(i))
            }
        } catch (ex: Exception) {
            DebugLog.e("DB", "trace_json illisible, réinitialisée", ex)
        }
        fun egale(t: DoubleArray, lat: Double, lon: Double) =
            Math.abs(t[0] - lat) < 0.0005 && Math.abs(t[1] - lon) < 0.0005
        fun pair(jo: org.json.JSONObject): Pair<DoubleArray, DoubleArray>? = try {
            val d = jo.getJSONArray("de"); val a = jo.getJSONArray("arr")
            Pair(
                doubleArrayOf(d.getDouble(0), d.getDouble(1)),
                doubleArrayOf(a.getDouble(0), a.getDouble(1))
            )
        } catch (ex: Exception) {
            null
        }
        var id = -1L
        var maxId = 0L
        val keep = ArrayList<org.json.JSONObject>()
        for (i in 0 until ja.length()) {
            val jo = ja.getJSONObject(i)
            maxId = maxOf(maxId, jo.optLong("id", 0L))
            val p = pair(jo)
            val m = p != null && (
                (egale(p.first, deLat, deLon) && egale(p.second, arrLat, arrLon)) ||
                    (egale(p.first, arrLat, arrLon) && egale(p.second, deLat, deLon))
                )
            if (m) id = jo.optLong("id", -1L) else keep.add(jo)
        }
        for (jo in keep) ja.put(jo)
        if (id < 0) id = maxId + 1
        val jo = org.json.JSONObject()
        jo.put("id", id)
        jo.put("de", org.json.JSONArray().put(deLat).put(deLon))
        jo.put("arr", org.json.JSONArray().put(arrLat).put(arrLon))
        val jp = org.json.JSONArray()
        for (p in pts) jp.put(org.json.JSONArray().put(p[0]).put(p[1]))
        jo.put("pts", jp)
        ja.put(jo)
        setTrace(journeeId, ja.toString())
        return id
    }

    /** Distance totale (km) de la journée : le tracé réel mémorisé est
     *  utilisé quand il existe, sinon la ligne droite entre étapes
     *  consécutives (distance de Haversine). */
    fun distanceJournee(journeeId: Long): Double {
        val j = journee(journeeId) ?: return 0.0
        val pts = etapes(journeeId).filter { it.lat != null && it.lon != null }
        if (pts.size < 2) return 0.0
        class Tr(val de: DoubleArray, val arr: DoubleArray, val pts: List<DoubleArray>)
        val traces = ArrayList<Tr>()
        try {
            j.traceJson?.let { json ->
                val ja = org.json.JSONArray(json)
                for (i in 0 until ja.length()) {
                    val jo = ja.getJSONObject(i)
                    val d = jo.getJSONArray("de"); val a = jo.getJSONArray("arr")
                    val p = jo.getJSONArray("pts")
                    val pl = ArrayList<DoubleArray>()
                    for (k in 0 until p.length()) {
                        val pp = p.getJSONArray(k)
                        pl.add(doubleArrayOf(pp.getDouble(0), pp.getDouble(1)))
                    }
                    traces.add(
                        Tr(
                            doubleArrayOf(d.getDouble(0), d.getDouble(1)),
                            doubleArrayOf(a.getDouble(0), a.getDouble(1)), pl
                        )
                    )
                }
            }
        } catch (ex: Exception) {
            DebugLog.e("DB", "trace_json illisible pour la distance", ex)
        }
        fun egale(x: DoubleArray, lat: Double, lon: Double) =
            Math.abs(x[0] - lat) < 0.0005 && Math.abs(x[1] - lon) < 0.0005
        var total = 0.0
        for (i in 0 until pts.size - 1) {
            val a = pts[i]; val b = pts[i + 1]
            val al = a.lat!!; val alo = a.lon!!; val bl = b.lat!!; val blo = b.lon!!
            val tr = traces.firstOrNull {
                (egale(it.de, al, alo) && egale(it.arr, bl, blo)) ||
                    (egale(it.arr, al, alo) && egale(it.de, bl, blo))
            }
            total += if (tr != null) {
                var s = 0.0
                for (k in 0 until tr.pts.size - 1) {
                    s += haversine(tr.pts[k][0], tr.pts[k][1], tr.pts[k + 1][0], tr.pts[k + 1][1])
                }
                s
            } else {
                haversine(al, alo, bl, blo)
            }
        }
        return total
    }

    private fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val h = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLon / 2) * Math.sin(dLon / 2)
        return r * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h))
    }

    /** Hôtel du séjour dont la période (date → date de fin) couvre la journée donnée. */
    fun hotelAssocie(sejourId: Long, date: String): DocumentItem? =
        documents(sejourId).firstOrNull { d ->
            d.type == DocumentType.HOTEL && d.lat != null && d.lon != null &&
                (d.date == null || d.date <= date) &&
                (d.dateFin == null || date <= d.dateFin)
        }

    /** Re-lie hôtels et journées après un changement de date (journée ou hôtel).
     *  Si une journée est sortie de la période de l'hôtel qui lui sert de
     *  départ/arrivée, on retire ce départ/arrivée et on supprime les trajets
     *  qui partaient ou arrivaient à l'hôtel.
     *  Retourne (nombre de trajets supprimés, nombre de journées modifiées). */
    fun resynchroniserHotels(sejourId: Long): Pair<Int, Int> {
        var trajetsSuppr = 0
        var modifs = 0
        val hotels = documents(sejourId).filter {
            it.type == DocumentType.HOTEL && it.lat != null && it.lon != null
        }
        if (hotels.isEmpty()) return 0 to 0
        fun proche(a: Double?, b: Double?) =
            a != null && b != null && Math.abs(a - b) < 0.0005
        for (j in journees(sejourId)) {
            val h = hotels.firstOrNull {
                (proche(j.departLat, it.lat) && proche(j.departLon, it.lon)) ||
                    (proche(j.arriveeLat, it.lat) && proche(j.arriveeLon, it.lon))
            } ?: continue
            val dans = (h.date == null || h.date <= j.date) &&
                (h.dateFin == null || j.date <= h.dateFin)
            DebugLog.i("RESYNC", "journée ${j.id} (${j.date}) hôtel ${h.id} dans=$dans")
            if (!dans) {
                // La journée est sortie du séjour hôtelier : trajets liés supprimés
                // puis hôtel retiré du départ et de l'arrivée.
                trajetsSuppr += supprimerTrajetsLies(j.id, h.lat, h.lon)
                db_updateJourneeSansHotel(j, h)
                modifs++
            }
        }
        return trajetsSuppr to modifs
    }

    private fun db_updateJourneeSansHotel(j: Journee, h: DocumentItem) {
        writableDatabase.update(
            "journees", ContentValues().apply {
                if (Math.abs((j.departLat ?: 0.0) - h.lat!!) < 0.0005 &&
                    Math.abs((j.departLon ?: 0.0) - h.lon!!) < 0.0005
                ) {
                    putNull("depart_nom"); putNull("depart_lat"); putNull("depart_lon")
                }
                if (Math.abs((j.arriveeLat ?: 0.0) - h.lat!!) < 0.0005 &&
                    Math.abs((j.arriveeLon ?: 0.0) - h.lon!!) < 0.0005
                ) {
                    putNull("arrivee_nom"); putNull("arrivee_lat"); putNull("arrivee_lon")
                }
            }, "id = ?", arrayOf(j.id.toString())
        )
    }

    /** Supprime les trajets de la journée dont un bout coincide avec le point donné. */
    private fun supprimerTrajetsLies(journeeId: Long, lat: Double?, lon: Double?): Int {
        if (lat == null || lon == null) return 0
        var n = 0
        for (e in etapes(journeeId)) {
            val tj = e.trajetJson ?: continue
            val o = try {
                org.json.JSONObject(tj)
            } catch (ex: Exception) {
                continue
            }
            fun proche(cle: String): Boolean {
                val a = o.optJSONArray(cle) ?: return false
                return Math.abs(a.getDouble(0) - lat) < 0.0005 &&
                    Math.abs(a.getDouble(1) - lon) < 0.0005
            }
            DebugLog.i("RESYNC", "étape ${e.id} de=${o.optJSONArray("de")} h=[$lat, $lon]")
            if (proche("de") || proche("arr")) {
                deleteEtape(e.id)
                n++
            }
        }
        return n
    }

    fun deleteJournee(id: Long) {
        writableDatabase.delete("etapes", "journee_id = ?", arrayOf(id.toString()))
        writableDatabase.delete("journees", "id = ?", arrayOf(id.toString()))
    }

    fun journeeDates(sejourId: Long): Set<String> {
        val out = HashSet<String>()
        readableDatabase.query("journees", null, "sejour_id = ?", arrayOf(sejourId.toString()), null, null, null)
            .useCursor { c ->
                val idx = c.getColumnIndex("date")
                while (c.moveToNext()) out.add(c.getString(idx))
            }
        return out
    }

    // ---------- Étapes ----------

    private fun curseurEtape(c: Cursor): Etape {
        val lat = if (c.isNull(5)) null else c.getDouble(5)
        val lon = if (c.isNull(6)) null else c.getDouble(6)
        val docId = if (c.isNull(7)) null else c.getLong(7)
        val rang = if (c.isNull(10)) null else c.getDouble(10)
        val ordre = if (c.isNull(11)) null else c.getDouble(11)
        val trajetJson = if (c.isNull(12)) null else c.getString(12)
        val lien = if (c.columnCount > 13 && !c.isNull(13)) c.getString(13) else null
        val marche = if (c.columnCount > 14 && !c.isNull(14)) c.getDouble(14) else null
        val trameJson = if (c.columnCount > 15 && !c.isNull(15)) c.getString(15) else null
        return Etape(
            c.getLong(0), c.getLong(1), c.getString(2), c.getString(3),
            c.getString(4) ?: "", lat, lon, docId, c.getString(8),
            c.getString(9), rang, ordre, trajetJson, lien, marche, trameJson
        )
    }

    /** Points GPS du séjour (étapes, départ/arrivée des journées, documents) pour la zone hors-ligne. */
    fun pointsDuSejour(sejourId: Long): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        val arg = sejourId.toString()
        readableDatabase.rawQuery(
            "SELECT lat, lon FROM etapes WHERE lat IS NOT NULL AND lon IS NOT NULL " +
                "AND journee_id IN (SELECT id FROM journees WHERE sejour_id = ?) " +
                "UNION ALL SELECT depart_lat, depart_lon FROM journees WHERE sejour_id = ? " +
                "AND depart_lat IS NOT NULL AND depart_lon IS NOT NULL " +
                "UNION ALL SELECT arrivee_lat, arrivee_lon FROM journees WHERE sejour_id = ? " +
                "AND arrivee_lat IS NOT NULL AND arrivee_lon IS NOT NULL " +
                "UNION ALL SELECT lat, lon FROM documents WHERE sejour_id = ? " +
                "AND lat IS NOT NULL AND lon IS NOT NULL",
            arrayOf(arg, arg, arg, arg)
        ).useCursor { c ->
            while (c.moveToNext()) out.add(doubleArrayOf(c.getDouble(0), c.getDouble(1)))
        }
        return out
    }

    fun etapes(journeeId: Long): List<Etape> {
        val out = ArrayList<Etape>()
        readableDatabase.rawQuery(
            ETAPE_SELECT +
                "WHERE e.journee_id = ? ORDER BY (e.ordre IS NULL), e.ordre, e.id",
            arrayOf(journeeId.toString())
        ).useCursor { c ->
            while (c.moveToNext()) out.add(curseurEtape(c))
        }
        return out
    }

    fun etape(id: Long): Etape? {
        readableDatabase.rawQuery(ETAPE_SELECT + "WHERE e.id = ?", arrayOf(id.toString()))
            .useCursor { c -> return if (c.moveToFirst()) curseurEtape(c) else null }
    }

    fun insertEtape(
        journeeId: Long, heure: String?, lieu: String?, description: String,
        lat: Double?, lon: Double?, documentId: Long?,
        heureFin: String? = null, rang: Double? = null, ordre: Double? = null,
        trajetJson: String? = null, lien: String? = null
    ): Long {
        val o = ordre ?: maxOrdre() + 1.0
        return writableDatabase.insert("etapes", null, ContentValues().apply {
            put("journee_id", journeeId)
            put("heure", heure)
            put("lieu", lieu)
            put("description", description)
            if (lat != null) put("lat", lat) else putNull("lat")
            if (lon != null) put("lon", lon) else putNull("lon")
            if (documentId != null) put("document_id", documentId) else putNull("document_id")
            put("heure_fin", heureFin)
            if (rang != null) put("rang", rang) else putNull("rang")
            put("ordre", o)
            if (trajetJson != null) put("trajet_json", trajetJson) else putNull("trajet_json")
            if (lien != null) put("lien", lien) else putNull("lien")
        })
    }

    private fun maxOrdre(): Double {
        readableDatabase.rawQuery("SELECT COALESCE(MAX(ordre), 0) FROM etapes", null).use { c ->
            return if (c.moveToFirst()) c.getDouble(0) else 0.0
        }
    }

    fun updateEtape(
        id: Long, heure: String?, lieu: String?, description: String,
        lat: Double?, lon: Double?, documentId: Long?,
        heureFin: String? = null, rang: Double? = null, ordre: Double? = null,
        lien: String? = null
    ) {
        writableDatabase.update("etapes", ContentValues().apply {
            put("heure", heure)
            put("lieu", lieu)
            put("description", description)
            if (lat != null) put("lat", lat) else putNull("lat")
            if (lon != null) put("lon", lon) else putNull("lon")
            if (documentId != null) put("document_id", documentId) else putNull("document_id")
            put("heure_fin", heureFin)
            if (rang != null) put("rang", rang) else putNull("rang")
            if (ordre != null) put("ordre", ordre)
            if (lien != null) put("lien", lien) else putNull("lien")
        }, "id = ?", arrayOf(id.toString()))
    }

    /** Distance à pied (km) mémorisée pour l'étape arrivée : segment depuis
     *  l'étape réelle précédente (null = pas de distance : trajet entre les
     *  deux, précédente hôtel, ou non calculée). Setter dédié : updateEtape
     *  ne touche pas cette colonne. */
    fun setMarche(etapeId: Long, km: Double?) {
        writableDatabase.update("etapes", ContentValues().apply {
            if (km != null) put("marche_m", km) else putNull("marche_m")
        }, "id = ?", arrayOf(etapeId.toString()))
    }

    /** Géométrie OSRM du chemin piéton mémorisée pour l'étape arrivée : JSON
     *  compact de couples [lat, lon] (voir encodeTrame), même convention que
     *  [setMarche]. Setter dédié : updateEtape ne touche pas cette colonne.
     *  null efface la trame (segment masqué ou position modifiée). */
    fun setTrame(etapeId: Long, trameJson: String?) {
        writableDatabase.update("etapes", ContentValues().apply {
            if (trameJson != null) put("trame_json", trameJson) else putNull("trame_json")
        }, "id = ?", arrayOf(etapeId.toString()))
    }

    /** Efface la trame mémorisée de la première étape réelle qui suit l'étape
     *  donnée : le segment qui part de cette étape vers la suivante a changé
     *  de paire de points, sa géométrie OSRM ne correspond plus (le routage
     *  sera refait à l'ouverture). */
    fun effacerTrameEtapeSuivante(journeeId: Long, etapeId: Long) {
        val lst = etapes(journeeId)
        val idx = lst.indexOfFirst { it.id == etapeId }
        if (idx < 0) return
        for (j in idx + 1 until lst.size) {
            val suiv = lst[j]
            if (suiv.trajetJson != null || suiv.description.startsWith("≈")) continue
            if (suiv.trameJson != null) setTrame(suiv.id, null)
            return
        }
    }

    /** Calcule et mémorise les distances à pied manquantes d'une journée
     *  (distance en ligne droite entre deux étapes réelles consécutives).
     *  Aucun calcul — et mémorisation effacée (distance et trame) — quand un
     *  trajet enregistré se trouve entre les deux points ou quand la
     *  précédente est l'hôtel du séjour. Retourne le nombre de lignes écrites. */
    fun calculerDistancesMarche(journeeId: Long, sejourId: Long, date: String): Int {
        val hotel = hotelAssocie(sejourId, date)
        var n = 0
        var prev: Etape? = null
        var trajetEntre = false
        for (e in etapes(journeeId)) {
            if (e.trajetJson != null || e.description.startsWith("≈")) {
                trajetEntre = true
                continue
            }
            val p = prev
            if (p != null) {
                val hotelDevant = hotel != null && p.documentId == hotel.id
                if (trajetEntre || hotelDevant || p.lat == null || p.lon == null ||
                    e.lat == null || e.lon == null
                ) {
                    // Segment masqué : distance et trame effacées ensemble.
                    if (e.marcheM != null || e.trameJson != null) {
                        setMarche(e.id, null)
                        setTrame(e.id, null)
                        n++
                    }
                } else if (e.marcheM == null) {
                    setMarche(e.id, haversine(p.lat!!, p.lon!!, e.lat!!, e.lon!!))
                    n++
                }
            }
            trajetEntre = false
            prev = e
        }
        return n
    }

    fun deleteEtape(id: Long) {
        val e = etape(id)
        // Le segment qui partait de cette étape vers la réelle étape suivante a
        // changé de paire de points : sa trame mémorisée est périmée.
        if (e != null) effacerTrameEtapeSuivante(e.journeeId, id)
        writableDatabase.delete("etapes", "id = ?", arrayOf(id.toString()))
        // Un trajet enregistré emporte son tracé sur la carte.
        val traceId = e?.trajetJson?.let {
            try {
                val j = org.json.JSONObject(it)
                if (j.has("traceId")) j.getLong("traceId") else null
            } catch (ex: Exception) {
                null
            }
        }
        if (e != null && traceId != null) supprimerTrace(e.journeeId, traceId)
    }

    private fun supprimerTrace(journeeId: Long, traceId: Long) {
        val json = journee(journeeId)?.traceJson ?: return
        try {
            val ja = org.json.JSONArray(json)
            val out = org.json.JSONArray()
            for (i in 0 until ja.length()) {
                val o = ja.getJSONObject(i)
                if (o.optLong("id", -1L) != traceId) out.put(o)
            }
            setTrace(journeeId, out.toString())
        } catch (ex: Exception) {
            DebugLog.e("CARTE", "suppression trace impossible", ex)
        }
    }

    companion object {
        private var instance: Db? = null
        private var appContexte: Context? = null

        /**
         * Retourne l'instance unique de [Db] pour l'application donnée.
         *
         * La clé est le contexte application : en production il n'y en a
         * qu'un, donc tous les appelants partagent le même helper (et la
         * même connexion SQLite). Sous Robolectric, chaque test possède sa
         * propre Application : si l'application courante diffère de celle
         * stockée, une nouvelle instance est créée.
         */
        fun of(context: Context): Db {
            val app = context.applicationContext
            synchronized(this) {
                val courante = instance
                if (courante != null && appContexte === app) return courante
                return Db(app).also {
                    instance = it
                    appContexte = app
                }
            }
        }
    }
}