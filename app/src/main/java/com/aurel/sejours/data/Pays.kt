package com.aurel.sejours.data

data class Pays(val nom: String, val lat: Double, val lon: Double, val zoom: Double)

object ListePays {
    val tous = listOf(
        Pays("Afrique du Sud", -29.0, 25.0, 5.0),
        Pays("Algérie", 28.0, 1.6, 5.0),
        Pays("Allemagne", 51.1, 10.4, 6.0),
        Pays("Argentine", -35.4, -65.2, 4.0),
        Pays("Australie", -25.3, 133.8, 4.0),
        Pays("Autriche", 47.5, 14.5, 7.0),
        Pays("Belgique", 50.6, 4.6, 8.0),
        Pays("Brésil", -10.8, -52.9, 4.0),
        Pays("Canada", 56.1, -106.3, 4.0),
        Pays("Chile", -35.7, -71.5, 5.0),
        Pays("Chine", 35.0, 104.0, 4.0),
        Pays("Colombie", 4.6, -74.1, 5.0),
        Pays("Corée du Sud", 36.5, 127.9, 7.0),
        Pays("Croatie", 45.4, 16.4, 7.0),
        Pays("Danemark", 56.0, 9.8, 7.0),
        Pays("Égypte", 26.8, 30.8, 6.0),
        Pays("Émirats arabes unis", 24.0, 54.0, 7.0),
        Pays("Espagne", 40.3, -3.7, 6.0),
        Pays("États-Unis", 39.8, -98.6, 4.0),
        Pays("Finlande", 63.0, 26.0, 5.0),
        Pays("France", 46.6, 2.4, 6.0),
        Pays("Grèce", 39.1, 22.0, 6.0),
        Pays("Hongrie", 47.2, 19.4, 7.0),
        Pays("Inde", 22.0, 79.0, 5.0),
        Pays("Indonésie", -2.5, 118.0, 5.0),
        Pays("Irlande", 53.4, -8.0, 7.0),
        Pays("Islande", 64.9, -18.6, 6.0),
        Pays("Italie", 42.8, 12.8, 6.0),
        Pays("Japon", 36.6, 138.2, 5.0),
        Pays("Luxembourg", 49.8, 6.1, 9.0),
        Pays("Malaisie", 4.2, 102.0, 6.0),
        Pays("Maroc", 31.9, -6.9, 6.0),
        Pays("Mexique", 23.6, -102.5, 5.0),
        Pays("Norvège", 61.0, 8.5, 5.0),
        Pays("Nouvelle-Zélande", -41.8, 172.8, 5.0),
        Pays("Pays-Bas", 52.2, 5.4, 8.0),
        Pays("Pérou", -9.2, -75.0, 5.0),
        Pays("Pologne", 52.0, 19.4, 6.0),
        Pays("Portugal", 39.6, -8.0, 7.0),
        Pays("République tchèque", 49.8, 15.5, 7.0),
        Pays("Roumanie", 45.9, 25.0, 7.0),
        Pays("Royaume-Uni", 54.0, -2.5, 6.0),
        Pays("Russie", 61.5, 60.0, 3.0),
        Pays("Sénégal", 14.5, -14.5, 7.0),
        Pays("Singapour", 1.35, 103.8, 10.0),
        Pays("Suède", 62.0, 15.0, 5.0),
        Pays("Suisse", 46.8, 8.2, 8.0),
        Pays("Thaïlande", 15.1, 101.0, 6.0),
        Pays("Tunisie", 34.0, 9.5, 7.0),
        Pays("Turquie", 39.0, 35.2, 6.0),
        Pays("Ukraine", 49.0, 31.5, 6.0),
        Pays("Vietnam", 16.0, 108.0, 6.0)
    )

    val noms = tous.map { it.nom }

    fun parNom(nom: String?): Pays? {
        if (nom.isNullOrBlank()) return null
        return tous.firstOrNull { it.nom.equals(nom.trim(), ignoreCase = true) }
    }
}