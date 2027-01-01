package com.aurel.sejours.data

/** Pays proposé dans le formulaire séjour : centre carte par défaut.
 *  `zone` : fuseau horaire IANA du pays — sert aux requêtes MOTIS/OSRM et à
 *  l'affichage des horaires (l'heure d'un trajet se vit dans le fuseau du
 *  PAYS du séjour, jamais dans celui de l'appareil ; bug 6h00→7h15 Tokyo).
 *  Pour les pays multi-fuseaux (États-Unis, Canada, Russie, Brésil, Australie…)
 *  le fuseau de la capitale/principale ville est taken comme approximation. */
data class Pays(
    val nom: String, val lat: Double, val lon: Double, val zoom: Double,
    val zone: String? = null
)

object ListePays {
    val tous = listOf(
        Pays("Afrique du Sud", -29.0, 25.0, 5.0, "Africa/Johannesburg"),
        Pays("Algérie", 28.0, 1.6, 5.0, "Africa/Algiers"),
        Pays("Allemagne", 51.1, 10.4, 6.0, "Europe/Berlin"),
        Pays("Argentine", -35.4, -65.2, 4.0, "America/Argentina/Buenos_Aires"),
        Pays("Australie", -25.3, 133.8, 4.0, "Australia/Sydney"),
        Pays("Autriche", 47.5, 14.5, 7.0, "Europe/Vienna"),
        Pays("Belgique", 50.6, 4.6, 8.0, "Europe/Brussels"),
        Pays("Brésil", -10.8, -52.9, 4.0, "America/Sao_Paulo"),
        Pays("Canada", 56.1, -106.3, 4.0, "America/Toronto"),
        Pays("Chile", -35.7, -71.5, 5.0, "America/Santiago"),
        Pays("Chine", 35.0, 104.0, 4.0, "Asia/Shanghai"),
        Pays("Colombie", 4.6, -74.1, 5.0, "America/Bogota"),
        Pays("Corée du Sud", 36.5, 127.9, 7.0, "Asia/Seoul"),
        Pays("Croatie", 45.4, 16.4, 7.0, "Europe/Zagreb"),
        Pays("Danemark", 56.0, 9.8, 7.0, "Europe/Copenhagen"),
        Pays("Égypte", 26.8, 30.8, 6.0, "Africa/Cairo"),
        Pays("Émirats arabes unis", 24.0, 54.0, 7.0, "Asia/Dubai"),
        Pays("Espagne", 40.3, -3.7, 6.0, "Europe/Madrid"),
        Pays("États-Unis", 39.8, -98.6, 4.0, "America/New_York"),
        Pays("Finlande", 63.0, 26.0, 5.0, "Europe/Helsinki"),
        Pays("France", 46.6, 2.4, 6.0, "Europe/Paris"),
        Pays("Grèce", 39.1, 22.0, 7.0, "Europe/Athens"),
        Pays("Hongrie", 47.2, 19.4, 7.0, "Europe/Budapest"),
        Pays("Inde", 22.0, 79.0, 5.0, "Asia/Kolkata"),
        Pays("Indonésie", -2.5, 118.0, 6.0, "Asia/Jakarta"),
        Pays("Irlande", 53.4, -8.0, 7.0, "Europe/Dublin"),
        Pays("Islande", 64.9, -18.6, 6.0, "Atlantic/Reykjavik"),
        Pays("Italie", 42.8, 12.8, 6.0, "Europe/Rome"),
        Pays("Japon", 36.6, 138.2, 5.0, "Asia/Tokyo"),
        Pays("Luxembourg", 49.8, 6.1, 9.0, "Europe/Luxembourg"),
        Pays("Malaisie", 4.2, 102.0, 6.0, "Asia/Kuala_Lumpur"),
        Pays("Maroc", 31.9, -6.9, 6.0, "Africa/Casablanca"),
        Pays("Mexique", 23.6, -102.5, 5.0, "America/Mexico_City"),
        Pays("Norvège", 61.0, 8.5, 5.0, "Europe/Oslo"),
        Pays("Nouvelle-Zélande", -41.8, 172.8, 5.0, "Pacific/Auckland"),
        Pays("Pays-Bas", 52.2, 5.4, 8.0, "Europe/Amsterdam"),
        Pays("Pérou", -9.2, -75.0, 5.0, "America/Lima"),
        Pays("Pologne", 52.0, 19.4, 6.0, "Europe/Warsaw"),
        Pays("Portugal", 39.6, -8.0, 7.0, "Europe/Lisbon"),
        Pays("République tchèque", 49.8, 15.5, 7.0, "Europe/Prague"),
        Pays("Roumanie", 45.9, 25.0, 7.0, "Europe/Bucharest"),
        Pays("Royaume-Uni", 54.0, -2.5, 6.0, "Europe/London"),
        Pays("Russie", 61.5, 60.0, 3.0, "Europe/Moscow"),
        Pays("Sénégal", 14.5, -14.5, 7.0, "Africa/Dakar"),
        Pays("Singapour", 1.35, 103.8, 10.0, "Asia/Singapore"),
        Pays("Suède", 62.0, 15.0, 5.0, "Europe/Stockholm"),
        Pays("Suisse", 46.8, 8.2, 8.0, "Europe/Zurich"),
        Pays("Thaïlande", 15.1, 101.0, 6.0, "Asia/Bangkok"),
        Pays("Tunisie", 34.0, 9.5, 7.0, "Africa/Tunis"),
        Pays("Turquie", 39.0, 35.2, 6.0, "Europe/Istanbul"),
        Pays("Ukraine", 49.0, 31.5, 6.0, "Europe/Kyiv"),
        Pays("Vietnam", 16.0, 108.0, 6.0, "Asia/Ho_Chi_Minh")
    )

    val noms = tous.map { it.nom }

    fun parNom(nom: String?): Pays? {
        if (nom.isNullOrBlank()) return null
        return tous.firstOrNull { it.nom.equals(nom.trim(), ignoreCase = true) }
    }

    /** Fuseau horaire du pays ; repli sur celui de l'appareil si le pays est
     *  inconnu ou sans fuseau tabulé. */
    fun zoneDe(nom: String?): java.time.ZoneId {
        val z = parNom(nom)?.zone
        if (z == null) return java.time.ZoneId.systemDefault()
        return try {
            java.time.ZoneId.of(z)
        } catch (e: Exception) {
            java.time.ZoneId.systemDefault()
        }
    }
}