package com.aurel.sejours.data

data class Sejour(
    val id: Long,
    val nom: String,
    val dateDebut: String,
    val dateFin: String,
    val pays: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val zoom: Double? = null,
    val couverture: String? = null
)

enum class DocumentType(val label: String, val emoji: String) {
    AVION("Avion", "✈️"),
    HOTEL("Hôtel", "🏨"),
    SPECTACLE("Spectacle", "🎭"),
    TRANSPORT("Transport", "🚆"),
    RESTAURANT("Restaurant", "🍽️"),
    VISITE("Visite", "🧭"),
    AUTRE("Autre", "📄");

    companion object {
        fun fromName(name: String?): DocumentType =
            values().firstOrNull { it.name == name } ?: AUTRE
    }
}

data class DocumentItem(
    val id: Long,
    val sejourId: Long,
    val nom: String,
    val type: DocumentType,
    val date: String?,
    val heure: String?,
    val fichier: String?,
    val notes: String?,
    val lat: Double? = null,
    val lon: Double? = null,
    val dateFin: String? = null,
    val heureFin: String? = null
)

data class Journee(
    val id: Long,
    val sejourId: Long,
    val date: String,
    val nom: String?,
    val departNom: String? = null,
    val departLat: Double? = null,
    val departLon: Double? = null,
    val arriveeNom: String? = null,
    val arriveeLat: Double? = null,
    val arriveeLon: Double? = null,
    val couverture: String? = null,
    val traceJson: String? = null
)

data class Etape(
    val id: Long,
    val journeeId: Long,
    val heure: String?,
    val lieu: String?,
    val description: String,
    val lat: Double?,
    val lon: Double?,
    val documentId: Long?,
    val documentNom: String?,
    val heureFin: String? = null,
    val rang: Double? = null,
    val ordre: Double? = null,
    val trajetJson: String? = null,
    val lien: String? = null,
    val marcheM: Double? = null,
    val trameJson: String? = null
)