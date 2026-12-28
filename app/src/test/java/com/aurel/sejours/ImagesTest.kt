package com.aurel.sejours

import com.aurel.sejours.util.calculerInSampleSize
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests unitaires de [calculerInSampleSize] (downsampling des images).
 *
 * JVM pur (pas de Robolectric) : la fonction est arithmétique pure et
 * n'utilise aucune API Android — seule la classe hébergeant
 * [com.aurel.sejours.util.decoderEchantillonne] référence BitmapFactory,
 * sans que ce soit mobilisé ici.
 */
class ImagesTest {

    // ------------------------------------------------- cas demandés

    @Test
    fun imageDejaPetiteResteASampleUn() {
        // 800×600 déjà contenu dans 2048 : aucun échantillonnage.
        assertEquals(1, calculerInSampleSize(800, 600, 2048))
    }

    @Test
    fun quatreMilleTroisCentsAvecCibleDeuxMilleDeuxCentsQuatreVingtHuit() {
        // 4000/2 = 2000 < 2048 : le facteur 2 ferait passer le plus grand
        // côté sous la cible, on reste à 1.
        assertEquals(1, calculerInSampleSize(4000, 3000, 2048))
    }

    @Test
    fun huitMilleSixMilleDonneDeux() {
        // 8000/2 = 4000 ≥ 2048 mais 8000/4 = 2000 < 2048 : facteur 2.
        assertEquals(2, calculerInSampleSize(8000, 6000, 2048))
    }

    @Test
    fun miniatureCentPasDEchantillonnage() {
        assertEquals(1, calculerInSampleSize(100, 100, 2048))
    }

    // ------------------------------------------------- bornes et cas limites

    @Test
    fun exactementLaCibleResteASampleUn() {
        assertEquals(1, calculerInSampleSize(2048, 2048, 2048))
        assertEquals(1, calculerInSampleSize(2048, 100, 2048))
    }

    @Test
    fun unPixelAuDelàDeLaCibleResteASampleUn() {
        // 2049/2 = 1024 < 2048 : impossible de descendre sous la cible.
        assertEquals(1, calculerInSampleSize(2049, 100, 2048))
    }

    @Test
    fun leFacteurEstToujoursUnePuissanceDeDeux() {
        // 16000 : /2=8000, /4=4000 ≥ 2048, /8=2000 < 2048 → 4.
        assertEquals(4, calculerInSampleSize(16000, 12000, 2048))
        // 32768 : /2…/16 ok (32768/16=2048 ≥ 2048), /32=1024 < 2048 → 16.
        assertEquals(16, calculerInSampleSize(32768, 24576, 2048))
    }

    @Test
    fun seuleLaPlusGrandeDimensionCompte() {
        // Image panoramicque fine : c'est la largeur qui pilote.
        assertEquals(2, calculerInSampleSize(6000, 300, 2048))
        assertEquals(2, calculerInSampleSize(300, 6000, 2048))
    }

    @Test
    fun dimensionsInvalidesRetournentUn() {
        assertEquals(1, calculerInSampleSize(0, 0, 2048))
        assertEquals(1, calculerInSampleSize(-1, 500, 2048))
        assertEquals(1, calculerInSampleSize(500, -1, 2048))
        assertEquals(1, calculerInSampleSize(4000, 3000, 0))
        assertEquals(1, calculerInSampleSize(4000, 3000, -2048))
    }

    @Test
    fun ciblePetiteEchantillonneFort() {
        // Vignette très petite : 1000/2=500 ≥ 100, /4=250 ≥ 100,
        // /8=125 ≥ 100, /16=62 < 100 → 8.
        assertEquals(8, calculerInSampleSize(1000, 800, 100))
    }
}