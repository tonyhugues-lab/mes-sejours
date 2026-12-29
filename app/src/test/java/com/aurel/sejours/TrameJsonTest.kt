package com.aurel.sejours

import com.aurel.sejours.util.decodeTrame
import com.aurel.sejours.util.encodeTrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Encodage/décodage de la géométrie piétonne (etapes.trame_json) : JSON
 *  compact de couples [lat, lon] arrondis à 6 décimales, aller-retour sans
 *  perte exploitable (±10⁻⁶ degré, ~10 cm). */
class TrameJsonTest {

    private val trame = listOf(
        doubleArrayOf(48.8566, 2.3522),
        doubleArrayOf(48.857, 2.353),
        doubleArrayOf(35.6895, 139.7005)
    )

    @Test
    fun allerRetourConserveLaGeometrie() {
        val decode = decodeTrame(encodeTrame(trame))
        assertEquals(3, decode!!.size)
        for (i in trame.indices) {
            assertEquals(trame[i][0], decode[i][0], 1e-6)
            assertEquals(trame[i][1], decode[i][1], 1e-6)
        }
    }

    @Test
    fun encodageCompactSixDecimales() {
        assertEquals(
            "[[48.856612,2.352246]]",
            encodeTrame(listOf(doubleArrayOf(48.8566123, 2.3522456)))
        )
        assertEquals("[[48.8,2.3]]", encodeTrame(listOf(doubleArrayOf(48.8, 2.3))))
    }

    @Test
    fun coordonneesNegatives() {
        val t = listOf(doubleArrayOf(-33.8688, 151.2093), doubleArrayOf(-33.87, 151.21))
        val d = decodeTrame(encodeTrame(t))
        assertEquals(2, d!!.size)
        assertEquals(-33.8688, d[0][0], 1e-6)
        assertEquals(151.2093, d[0][1], 1e-6)
    }

    @Test
    fun encodeurNullOuVideRenvoieNull() {
        assertNull(encodeTrame(null))
        assertNull(encodeTrame(emptyList()))
    }

    @Test
    fun decodeurAbsentIllisibleOuVideRenvoieNull() {
        assertNull(decodeTrame(null))
        assertNull(decodeTrame(""))
        assertNull(decodeTrame("   "))
        assertNull(decodeTrame("pas du json"))
        assertNull(decodeTrame("[]"))
        assertNull(decodeTrame("{}"))
    }
}