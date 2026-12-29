package com.aurel.sejours.util

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Infos complémentaires sur un point via Nominatim (recherche ou géocodage
 * inversé), partagées entre le picker de carte (recherche) et le détail
 * d'étape (position) : nom le plus lisible (fr, en, romaji, puis local),
 * type OSM traduit en français et lieu (ville/pays).
 */
object PoiInfos {

    data class Resume(val lat: Double, val lon: Double, val nom: String, val sous: String)

    private const val UA = "MesSejoursApp/1.0 (application personnelle)"

    /** Type OSM traduit en français pour la sous-ligne des résultats. */
    fun typeEnFrancais(cls: String, type: String): String = when (type) {
        "restaurant" -> "Restaurant"
        "cafe" -> "Café"
        "bar" -> "Bar"
        "fast_food" -> "Restauration rapide"
        "hotel" -> "Hôtel"
        "museum" -> "Musée"
        "attraction" -> "Attraction touristique"
        "viewpoint" -> "Point de vue"
        "artwork" -> "Œuvre d'art"
        "gallery" -> "Galerie"
        "theatre" -> "Théâtre"
        "cinema" -> "Cinéma"
        "park" -> "Parc"
        "garden" -> "Jardin"
        "zoo" -> "Zoo"
        "aquarium" -> "Aquarium"
        "archaeological_site" -> "Site archéologique"
        "board" -> "Panneau d'information"
        "information" -> "Panneau d'information"
        "place_of_worship" -> "Lieu de culte"
        "shinto_shrine" -> "Sanctuaire shinto"
        "temple" -> "Temple"
        "station" -> "Gare"
        "bus_station" -> "Gare routière"
        "ferry_terminal" -> "Terminal ferry"
        "airport" -> "Aéroport"
        "shop" -> "Boutique"
        "marketplace" -> "Marché"
        "city" -> "Ville"
        "administrative" -> "Division administrative"
        "country" -> "Pays"
        "state" -> "Région"
        "suburb" -> "Quartier"
        "neighbourhood" -> "Quartier"
        "house" -> "Maison"
        "track" -> "Chemin"
        "residential" -> "Rue"
        "footway" -> "Sentier"
        "pedestrian" -> "Zone piétonne"
        "path" -> "Sentier"
        "steps" -> "Escalier"
        "building" -> "Bâtiment"
        "yes" -> "Bâtiment"
        else -> type.ifEmpty { if (cls == "highway") "Voie" else cls }
    }

    /** Résumé d'un point Nominatim : nom lisible en tête (sinon adresse
     *  complète), sous-ligne type français · lieu sans doublon. */
    fun resume(o: JSONObject, lat: Double, lon: Double): Resume {
        val nd = o.optJSONObject("namedetails")
        val nom = sequenceOf(
            nd?.optString("name:fr"),
            nd?.optString("name:en"),
            nd?.optString("name:ja-Latn"),
            o.optString("name")
        ).firstOrNull { !it.isNullOrEmpty() } ?: ""
        val ad = o.optJSONObject("address")
        val parts = sequenceOf(
            ad?.optString("road"),
            ad?.optString("neighbourhood"),
            ad?.optString("suburb"),
            ad?.optString("city"),
            ad?.optString("province"),
            ad?.optString("country")
        ).filter { !it.isNullOrEmpty() }.distinct().toList()
        val type = typeEnFrancais(o.optString("class"), o.optString("type"))
        return if (nom.isNotEmpty()) {
            Resume(
                lat, lon, nom,
                listOf(type, parts.joinToString(", "))
                    .filter { it.isNotEmpty() }.joinToString(" · ")
            )
        } else {
            Resume(lat, lon, parts.joinToString(", "), type)
        }
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", UA)
        conn.connectTimeout = 10000
        conn.readTimeout = 10000
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    /** Recherche par nom (picker de carte). */
    fun rechercher(q: String): List<Resume> {
        val texte = get(
            "https://nominatim.openstreetmap.org/search?format=json&limit=6" +
                "&accept-language=fr&addressdetails=1&namedetails=1" +
                "&q=" + URLEncoder.encode(q, "UTF-8")
        )
        val arr = JSONArray(texte)
        val out = ArrayList<Resume>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(resume(o, o.getDouble("lat"), o.getDouble("lon")))
        }
        return out
    }

    /** Géocodage inversé d'un point (détail d'étape) ; null si rien de lisible. */
    fun reverse(lat: Double, lon: Double): Resume? {
        val texte = get(
            "https://nominatim.openstreetmap.org/reverse?format=json&lat=$lat&lon=$lon" +
                "&zoom=18&addressdetails=1&namedetails=1&accept-language=fr"
        )
        val o = JSONObject(texte)
        val r = resume(o, lat, lon)
        return if (r.nom.isEmpty() && r.sous.isEmpty()) null else r
    }
}