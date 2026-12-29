package com.aurel.sejours

import com.aurel.sejours.data.Db
import com.aurel.sejours.data.DocumentType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Import / export d'un séjour (avec documents, journées et étapes) au format JSON.
 * Tout est exporté : GPS, tracés, couverture séjour/journée et fichiers joints
 * (documents), embarqués en base64.
 */
object SejourJson {

    private fun JSONObject.dbl(cle: String): Double? =
        if (has(cle) && !isNull(cle)) getDouble(cle) else null

    private fun JSONObject.str(cle: String): String? =
        if (has(cle) && !isNull(cle)) optString(cle).ifEmpty { null } else null

    fun exportJson(db: Db, sejourId: Long, filesDir: java.io.File): String {
        val s = db.sejour(sejourId) ?: throw IllegalStateException("Séjour introuvable")
        val sj = JSONObject()
        sj.put("nom", s.nom)
        sj.put("date_debut", s.dateDebut)
        sj.put("date_fin", s.dateFin)
        sj.putOpt("pays", s.pays)
        sj.putOpt("lat", s.lat)
        sj.putOpt("lon", s.lon)
        sj.putOpt("zoom", s.zoom)
        s.couverture?.let { p ->
            val f = java.io.File(p)
            if (f.exists()) {
                sj.put("couverture_b64", android.util.Base64.encodeToString(
                    f.readBytes(), android.util.Base64.NO_WRAP))
            }
        }

        val docs = JSONArray()
        for (d in db.documents(sejourId)) {
            val o = JSONObject()
            o.put("nom", d.nom)
            o.put("type", d.type.name)
            o.putOpt("date", d.date)
            o.putOpt("heure", d.heure)
            d.fichier?.let { p ->
                val f = java.io.File(p)
                o.put("fichier_nom", f.name)
                if (f.exists()) {
                    o.put("fichier_b64", android.util.Base64.encodeToString(
                        f.readBytes(), android.util.Base64.NO_WRAP))
                }
            }
            o.putOpt("notes", d.notes)
            o.putOpt("lat", d.lat)
            o.putOpt("lon", d.lon)
            o.putOpt("date_fin", d.dateFin)
            o.putOpt("heure_fin", d.heureFin)
            docs.put(o)
        }
        sj.put("documents", docs)

        val jours = JSONArray()
        for (j in db.journees(sejourId)) {
            val o = JSONObject()
            o.put("date", j.date)
            o.putOpt("nom", j.nom)
            o.putOpt("depart_nom", j.departNom)
            o.putOpt("depart_lat", j.departLat)
            o.putOpt("depart_lon", j.departLon)
            o.putOpt("arrivee_nom", j.arriveeNom)
            o.putOpt("arrivee_lat", j.arriveeLat)
            o.putOpt("arrivee_lon", j.arriveeLon)
            j.couverture?.let { p ->
                val f = java.io.File(p)
                if (f.exists()) {
                    o.put("couverture_b64", android.util.Base64.encodeToString(
                        f.readBytes(), android.util.Base64.NO_WRAP))
                }
            }
            o.putOpt("trace_json", j.traceJson)
            val etapes = JSONArray()
            for (e in db.etapes(j.id)) {
                val eo = JSONObject()
                eo.putOpt("heure", e.heure)
                eo.putOpt("lieu", e.lieu)
                eo.put("description", e.description)
                eo.putOpt("lat", e.lat)
                eo.putOpt("lon", e.lon)
                eo.putOpt("document", e.documentNom)
                eo.putOpt("heure_fin", e.heureFin)
                eo.putOpt("ordre", e.ordre)
                eo.putOpt("rang", e.rang)
                eo.putOpt("trajet_json", e.trajetJson)
                eo.putOpt("lien", e.lien)
                eo.putOpt("marche_m", e.marcheM)
                eo.putOpt("trame_json", e.trameJson)
                etapes.put(eo)
            }
            o.put("etapes", etapes)
            jours.put(o)
        }
        sj.put("journees", jours)

        val root = JSONObject()
        root.put("type", "mes-sejours")
        root.put("version", 1)
        root.put("sejour", sj)
        return root.toString(2)
    }

    /** Importe un séjour depuis un JSON exporté ; renvoie l'identifiant du séjour cible. */
    fun importJson(db: Db, text: String, filesDir: java.io.File): Long {
        val root = JSONObject(text)
        if (root.optString("type") != "mes-sejours")
            throw IllegalArgumentException("Ce fichier n'est pas un export « Mes Séjours ».")
        val sj = root.getJSONObject("sejour")
        // « sejour_cible » : ajouter la journée à un séjour existant plutôt qu'en créer un.
        val cible = root.optString("sejour_cible").ifEmpty { null }
        val sid = cible?.let { c -> db.sejours().firstOrNull { it.nom == c }?.id }
            ?: run {
                val nom = sj.optString("nom").ifBlank { "Séjour importé" }
                // Couverture du séjour éventuellement embarquée en base64.
                var cov: String? = null
                val b64S = sj.optString("couverture_b64").ifEmpty { null }
                if (b64S != null) {
                    try {
                        val dir = java.io.File(filesDir, "couvertures").apply { mkdirs() }
                        val f = java.io.File(dir, "imp_sejour_${System.currentTimeMillis()}.jpg")
                        f.writeBytes(android.util.Base64.decode(b64S, android.util.Base64.NO_WRAP))
                        cov = f.absolutePath
                    } catch (ex: Exception) {
                        DebugLog.e("APP", "couverture séjour illisible", ex)
                    }
                }
                db.insertSejour(
                    nom,
                    sj.optString("date_debut"),
                    sj.optString("date_fin"),
                    sj.str("pays"),
                    sj.dbl("lat"), sj.dbl("lon"), sj.dbl("zoom"),
                    cov
                )
            }

        // Documents d'abord : les étapes peuvent y être liées par nom.
        // Avec « sejour_cible » : fusion (document existant mis à jour, sinon créé).
        val docParNom = HashMap<String, Long>()
        val docsEx = db.documents(sid).toMutableList()
        val docs = sj.optJSONArray("documents") ?: JSONArray()
        for (i in 0 until docs.length()) {
            val o = docs.getJSONObject(i)
            val nomDoc = o.optString("nom").ifBlank { "Document" }
            val type = DocumentType.fromName(o.optString("type"))
            val date = o.str("date"); val heure = o.str("heure")
            val notes = o.str("notes")
            val lat = o.dbl("lat"); val lon = o.dbl("lon")
            val dateFin = o.str("date_fin"); val heureFin = o.str("heure_fin")
            val exist = docsEx.firstOrNull { it.nom == nomDoc }
            // Fichier joint au document (base64) présent dans le JSON : copié
            // dans files/docs/<séjour>/ comme un fichier choisi à la main.
            val b64Doc = o.optString("fichier_b64").ifEmpty { null }
            var fichierDoc = exist?.fichier
            if (b64Doc != null) {
                try {
                    val nettoye = (o.optString("fichier_nom").ifEmpty { nomDoc })
                        .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val dir = java.io.File(filesDir, "docs/$sid").apply { mkdirs() }
                    val f = java.io.File(dir, "${System.currentTimeMillis()}_$nettoye")
                    f.writeBytes(android.util.Base64.decode(b64Doc, android.util.Base64.NO_WRAP))
                    fichierDoc = f.absolutePath
                } catch (ex: Exception) {
                    DebugLog.e("APP", "document fichier_b64 illisible", ex)
                }
            }
            val idDoc = if (exist != null) {
                // Conserve le fichier déjà joint (non exporté), sauf si un nouveau est fourni.
                db.updateDocument(
                    exist.id, nomDoc, type, date, heure, fichierDoc, notes,
                    lat, lon, dateFin, heureFin
                )
                exist.id
            } else {
                val newId = db.insertDocument(
                    sid, nomDoc, type, date, heure, fichierDoc, notes,
                    lat, lon, dateFin, heureFin
                )
                db.document(newId)?.let { docsEx.add(it) }
                newId
            }
            docParNom[nomDoc] = idDoc
        }

        val jours = sj.optJSONArray("journees")
            ?: root.optJSONArray("journees")   // tolère un journees au niveau racine
            ?: JSONArray()
        val joursEx = db.journees(sid).associateBy { it.date }
        for (i in 0 until jours.length()) {
            val o = jours.getJSONObject(i)
            val date = o.optString("date")
            val nom = o.str("nom")
            val departNom = o.str("depart_nom")
            val departLat = o.dbl("depart_lat"); val departLon = o.dbl("depart_lon")
            val arriveeNom = o.str("arrivee_nom")
            val arriveeLat = o.dbl("arrivee_lat"); val arriveeLon = o.dbl("arrivee_lon")
            // Couverture éventuelle embarquée en base64.
            var couverture: String? = null
            val b64 = o.optString("couverture_b64").ifEmpty { null }
            if (b64 != null) {
                try {
                    val dir = java.io.File(filesDir, "couvertures").apply { mkdirs() }
                    val f = java.io.File(dir, "imp_${System.currentTimeMillis()}_$i.jpg")
                    f.writeBytes(android.util.Base64.decode(b64, android.util.Base64.NO_WRAP))
                    couverture = f.absolutePath
                } catch (ex: Exception) {
                    DebugLog.e("APP", "couverture import illisible", ex)
                }
            }
            // Tracé de la journée éventuel (trajets réels).
            val trace = o.str("trace_json")
            val exist = joursEx[date]
            val jid = if (exist != null) {
                // Fusion : met la journée à jour et remplace ses étapes.
                db.updateJournee(
                    exist.id, date, nom, departNom, departLat, departLon,
                    arriveeNom, arriveeLat, arriveeLon,
                    couverture ?: exist.couverture,
                    trace ?: exist.traceJson
                )
                db.etapes(exist.id).forEach { db.deleteEtape(it.id) }
                exist.id
            } else {
                db.insertJournee(
                    sid, date, nom,
                    departNom, departLat, departLon,
                    arriveeNom, arriveeLat, arriveeLon,
                    couverture, trace
                )
            }
            val etapes = o.optJSONArray("etapes") ?: JSONArray()
            for (k in 0 until etapes.length()) {
                val eo = etapes.getJSONObject(k)
                val docNom = eo.str("document")
                val newId = db.insertEtape(
                    jid,
                    eo.str("heure"),
                    eo.str("lieu"),
                    eo.optString("description"),
                    eo.dbl("lat"), eo.dbl("lon"),
                    docNom?.let { docParNom[it] },
                    eo.str("heure_fin"),
                    eo.dbl("rang"),
                    eo.dbl("ordre"),
                    eo.str("trajet_json"),
                    eo.str("lien")
                )
                eo.dbl("marche_m")?.let { db.setMarche(newId, it) }
                eo.str("trame_json")?.let { db.setTrame(newId, it) }
            }
        }
        DebugLog.i("APP", "import JSON : séjour id $sid")
        return sid
    }
}