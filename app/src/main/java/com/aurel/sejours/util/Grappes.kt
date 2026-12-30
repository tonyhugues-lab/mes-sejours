package com.aurel.sejours.util

/**
 * Clustering « grappe grille maison » pour la carte des journées.
 *
 * Logique pure JVM : aucune référence Android ni osmdroid. On regroupe des
 * coordonnées **pixel** (déjà projetées depuis des GeoPoint par l'appelant)
 * selon une grille de [cellPx] pixels de côté. Chaque point appartient à la
 * cellule `(floor(x / cellPx), floor(y / cellPx))`.
 *
 * [grouper] renvoie la liste de **tous** les groupes (cellules non vides),
 * y compris ceux d'un seul point : le tri « marqueur simple » vs « grappe »
 * (taille ≥ 2) est laissé à l'appelant, conformément à la maquette validée
 * (bulles numérotées teal quand ≥ 2 points dans une cellule).
 */

/**
 * Un groupe de points tombant dans la même cellule de la grille pixel.
 *
 * @param cellule       coordonnées de la cellule `(colonne, ligne)` dans la grille.
 * @param points        coordonnées pixel `(x, y)` des points du groupe, dans l'ordre d'entrée.
 * @param centrePixel   moyenne des centres de cellule des points du groupe ; comme tous
 *                      les points partagent la même cellule, cela revient au centre de
 *                      cette cellule : `((col + 0.5) * cellPx, (lig + 0.5) * cellPx)`.
 */
data class Grappe(
    val cellule: Pair<Int, Int>,
    val points: List<Pair<Double, Double>>,
    val centrePixel: Pair<Double, Double>
)

/**
 * Regroupe des coordonnées pixel selon une grille de [cellPx] pixels.
 *
 * - cellule d'un point `(x, y)` = `(floor(x / cellPx), floor(y / cellPx))` ;
 * - seules les cellules **non vides** apparaissent dans le résultat (aucune
 *   cellule vide n'est renvoyée) ;
 * - l'ordre de parcours des groupes suit l'ordre d'apparition des cellules
 *   dans [coords] (première occurrence), et l'ordre des points au sein d'un
 *   groupe suit l'ordre d'entrée.
 *
 * Les groupes de taille 1 sont renvoyés comme les autres : à l'appelant de
 * décider s'il les affiche comme marqueurs simples ou les agrège.
 *
 * @return la liste des groupes (cellules non vides), jamais nulle.
 */
fun grouper(coords: List<Pair<Double, Double>>, cellPx: Double): List<Grappe> {
    require(cellPx > 0) { "cellPx doit être strictement positif" }
    if (coords.isEmpty()) return emptyList()

    // Regroupement par cellule, en conservant l'ordre d'apparition des cellules.
    val parCellule = LinkedHashMap<Pair<Int, Int>, MutableList<Pair<Double, Double>>>()
    for ((x, y) in coords) {
        val colonne = Math.floor(x / cellPx).toInt()
        val ligne = Math.floor(y / cellPx).toInt()
        parCellule.getOrPut(colonne to ligne) { mutableListOf() }.add(x to y)
    }

    return parCellule.map { (cellule, points) ->
        // Centre = moyenne des centres de cellule des points du groupe. Tous
        // les points partagent la même cellule, donc cela vaut le centre de
        // cette cellule ; on reste littéraux vis-à-vis de la spec.
        val centreX = points.map { (Math.floor(it.first / cellPx) + 0.5) * cellPx }.average()
        val centreY = points.map { (Math.floor(it.second / cellPx) + 0.5) * cellPx }.average()
        Grappe(cellule = cellule, points = points, centrePixel = centreX to centreY)
    }
}

/**
 * Décalages en pixels pour disperser des coordonnées identiques.
 *
 * POURQUOI : deux étapes saisies aux coordonnées EXACTEMENT identiques
 * (ex. « Achats Kappabashi » et « Kappabashi-dōri shopping street »,
 * 35.71425/139.7889) projettent au MÊME pixel à tout zoom — la grille de
 * [grouper] ne dépend que du pixel projeté, donc ces points tombent
 * toujours dans la même cellule et la grappe hexagone ne se résout
 * jamais, même au zoom maximum. Au grand zoom, l'utilisateur veut voir
 * chaque étape : cette fonction écarte les doublons sur un cercle plutôt
 * que de les superposer.
 *
 * REGROUPEMENT : deux coordonnées sont considérées identiques si leur
 * arrondi à 1e-6 degré (≈ 10 cm) coïncide — sous cette précision, deux
 * points saisis séparément au même endroit sont le même point.
 *
 * Pour chaque groupe de k ≥ 2 membres, renvoie k décalages en pixels sur
 * un cercle de rayon [rayonPx] : angle de départ -90° (haut de l'écran),
 * pas de 360/k dans le sens horaire, ordre d'apparition conservé (le
 * i-ème membre du groupe reçoit le i-ème décalage). Un groupe d'un seul
 * membre reçoit le décalage (0,0) — rien à disperser.
 *
 * Les décalages seules sont renvoyées, alignées sur [coords] (même
 * longueur, même ordre) : l'appelant pose chaque membre à l'ancre du
 * groupe — la coordonnée du PREMIER membre — plus son décalage. Les
 * coordonnées des membres d'un groupe restent donc celle de l'ancre.
 *
 * Logique pure JVM : aucune référence Android ni osmdroid (comme [grouper]).
 */
fun disperser(
    coords: List<Pair<Double, Double>>,
    rayonPx: Double
): List<Pair<Double, Double>> {
    require(rayonPx > 0) { "rayonPx doit être strictement positif" }
    if (coords.isEmpty()) return emptyList()

    // Regroupement par coordonnées identiques (arrondi à 1e-6 degré),
    // ordre d'apparition des groupes et des membres conservé.
    val parCle = LinkedHashMap<Pair<Long, Long>, MutableList<Int>>()
    for ((i, c) in coords.withIndex()) {
        val cle = Math.round(c.first * 1e6) to Math.round(c.second * 1e6)
        parCle.getOrPut(cle) { mutableListOf() }.add(i)
    }

    // Décalage (0,0) par défaut : les groupes d'un seul membre le gardent.
    val decalages = MutableList(coords.size) { 0.0 to 0.0 }
    for ((_, indices) in parCle) {
        val k = indices.size
        if (k < 2) continue
        for ((j, i) in indices.withIndex()) {
            // -90° = haut de l'écran ; pas horaire de 360/k entre deux membres.
            val angle = Math.toRadians(-90.0 + j * 360.0 / k)
            decalages[i] =
                rayonPx * Math.cos(angle) to rayonPx * Math.sin(angle)
        }
    }
    return decalages
}