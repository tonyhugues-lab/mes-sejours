package com.aurel.sejours

import com.aurel.sejours.data.Db
import com.aurel.sejours.data.DocumentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Tests unitaires de la couche SQLite [Db] (Robolectric : SQLite réel) :
 * schéma complet, aller-retour des champs optionnels, suppressions en cascade,
 * comptages et tracés.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DbTest {

    private lateinit var db: Db

    @Before
    fun setup() {
        db = Db(RuntimeEnvironment.getApplication())
    }

    private fun colonnes(table: String): List<String> {
        val raw = RuntimeEnvironment.getApplication()
            .openOrCreateDatabase("sejours.db", 0, null)
        raw.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val noms = ArrayList<String>()
            while (c.moveToNext()) noms.add(c.getString(1))
            return noms
        }
    }

    private fun sejourMinimal(nom: String = "S"): Long =
        db.insertSejour(nom, "2027-06-01", "2027-06-02", null, null, null, null)

    @Test
    fun schemaTablesEtColonnesAttendues() {
        // Régression v91 : une colonne oubliée au CREATE TABLE casse les SELECT.
        db.sejours() // force la création du fichier par le helper avant le PRAGMA
        val etapes = colonnes("etapes")
        for (col in listOf("journee_id", "heure", "lat", "lon", "heure_fin", "rang", "trajet_json", "lien", "marche_m", "trame_json")) {
            assertTrue("colonne etapes.$col absente : $etapes", col in etapes)
        }
        val journees = colonnes("journees")
        for (col in listOf("sejour_id", "date", "trace_json", "couverture", "depart_lat", "arrivee_lat")) {
            assertTrue("colonne journees.$col absente : $journees", col in journees)
        }
        val docs = colonnes("documents")
        for (col in listOf("sejour_id", "nom", "type", "fichier", "lat", "lon")) {
            assertTrue("colonne documents.$col absente : $docs", col in docs)
        }
    }

    @Test
    fun lienEtapeNullParDefautPuisValeur() {
        val sid = sejourMinimal()
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "Lieu", "desc", null, null, null)
        db.insertEtape(jid, "11:00", "Lieu2", "desc", null, null, null, lien = "https://example.org")
        val es = db.etapes(jid)
        assertEquals(2, es.size)
        assertNull(es[0].lien)
        assertEquals("https://example.org", es[1].lien)
    }

    @Test
    fun suppressionSejourEnCascade() {
        val sid = sejourMinimal()
        val dirDocs = java.io.File(RuntimeEnvironment.getApplication().filesDir, "docs/$sid")
            .apply { mkdirs() }
        val did = db.insertDocument(
            sid, "Doc", DocumentType.VISITE, null, null,
            java.io.File(dirDocs, "f.png").absolutePath, null, null, null, null, null
        )
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "Lieu", "desc", 1.0, 2.0, did)
        assertEquals(1, db.nbDocuments(sid))
        assertEquals(1, db.nbJournees(sid))
        assertEquals(1, db.nbEtapes(jid))

        db.deleteSejour(sid)

        assertNull(db.sejour(sid))
        assertEquals(0, db.journees(sid).size)
        assertEquals(0, db.documents(sid).size)
        assertEquals(0, db.etapes(jid).size)
    }

    @Test
    fun comptagesEtLectureSejour() {
        val sid = sejourMinimal("Lecture")
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "Lieu", "desc", null, null, null)
        db.insertEtape(jid, "11:00", "Lieu2", "desc", null, null, null)
        assertEquals(1, db.nbJournees(sid))
        assertEquals(2, db.nbEtapes(jid))
        assertEquals("Lecture", db.sejour(sid)?.nom)
        assertEquals(listOf(sid), db.sejours().map { it.id })
    }

    @Test
    fun volumesToutesTables() {
        // Sème 2 séjours, 2 journées, 3 étapes, 1 document et vérifie les comptes.
        // Les photos de la galerie ne sont jamais stockées en base : hors périmètre.
        val sid1 = sejourMinimal("A")
        val sid2 = sejourMinimal("B")
        val j1 = db.insertJournee(sid1, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        val j2 = db.insertJournee(sid2, "2027-07-01", "J2", null, null, null, null, null, null, null, null)
        db.insertEtape(j1, "10:00", "Lieu", "desc", null, null, null)
        db.insertEtape(j1, "11:00", "Lieu2", "desc", null, null, null)
        db.insertEtape(j2, "09:00", "Lieu3", "desc", null, null, null)
        db.insertDocument(
            sid1, "Doc", DocumentType.VISITE, null, null, null, null, null, null, null, null
        )
        assertEquals(
            mapOf(
                "sejours" to 2L,
                "journees" to 2L,
                "etapes" to 3L,
                "documents" to 1L,
            ),
            db.volumes().toMap()
        )
        // Comptage simple par table aussi disponible.
        assertEquals(2L, db.nbLignes("sejours"))
    }

    @Test
    fun traceSauvegardeeEtDistance() {
        val sid = sejourMinimal()
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        assertEquals(0.0, db.distanceJournee(jid), 0.0001)
        db.insertEtape(jid, "10:00", "A", "d", 45.9, 6.1, null)
        db.insertEtape(jid, "11:00", "B", "d", 45.93, 6.15, null)
        assertTrue(db.distanceJournee(jid) > 0.0)
        db.setTrace(
            jid,
            """[{"id":1,"de":[45.9,6.1],"arr":[45.93,6.15],"pts":[[45.9,6.1],[45.915,6.125],[45.93,6.15]]}]"""
        )
        val j = db.journee(jid)
        assertNotNull(j?.traceJson)
        assertTrue(db.distanceJournee(jid) > 0.0)
    }

    @Test
    fun distancesMarcheCalculeesEtConservees() {
        val sid = sejourMinimal()
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "A", "d", 45.9, 6.1, null)
        db.insertEtape(jid, "11:00", "B", "d", 45.93, 6.15, null)
        db.insertEtape(jid, "12:00", "T", "≈ trajet", null, null, null, trajetJson = "{}")
        db.insertEtape(jid, "13:00", "C", "d", 46.0, 6.2, null)
        // B porte la distance depuis A ; C est couvert par le trajet : pas de distance.
        assertEquals(1, db.calculerDistancesMarche(jid, sid, "2027-06-01"))
        val lst = db.etapes(jid)
        assertNotNull(lst[1].marcheM)
        assertNull(lst[3].marcheM)
        // updateEtape ne touche pas la distance mémorisée.
        db.updateEtape(lst[1].id, "11:30", "B2", "d", 45.93, 6.15, null)
        assertNotNull(db.etape(lst[1].id)?.marcheM)
    }

    @Test
    fun updateEtapeConserveLienEtTrajet() {
        val sid = sejourMinimal()
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "Lieu", "desc", null, null, null, lien = "https://a")
        val e = db.etapes(jid).first()
        db.updateEtape(
            e.id, heure = "12:30", lieu = "Nouveau",
            description = e.description ?: "", lat = null, lon = null,
            documentId = null, lien = e.lien
        )
        val e2 = db.etapes(jid).first()
        assertEquals("12:30", e2.heure)
        assertEquals("Nouveau", e2.lieu)
        assertEquals("https://a", e2.lien)
    }

    @Test
    fun trameMemoriseeRelueEtEffaceeQuandSegmentMasque() {
        val sid = sejourMinimal()
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "A", "d", 45.9, 6.1, null)
        db.insertEtape(jid, "11:00", "B", "d", 45.93, 6.15, null)
        db.insertEtape(jid, "12:00", "T", "≈ trajet", null, null, null, trajetJson = "{}")
        db.insertEtape(jid, "13:00", "C", "d", 46.0, 6.2, null)
        db.calculerDistancesMarche(jid, sid, "2027-06-01")
        val lst = db.etapes(jid)
        // Trame mémorisée sur l'étape arrivée (même convention que marche_m).
        db.setTrame(lst[1].id, "[[45.9,6.1],[45.93,6.15]]")
        db.setTrame(lst[3].id, "[[45.93,6.15],[46.0,6.2]]")
        assertEquals("[[45.9,6.1],[45.93,6.15]]", db.etape(lst[1].id)?.trameJson)
        // updateEtape ne touche pas la trame (comme marche_m).
        db.updateEtape(lst[1].id, "11:30", "B2", "d", 45.93, 6.15, null)
        assertEquals("[[45.9,6.1],[45.93,6.15]]", db.etape(lst[1].id)?.trameJson)
        // Segment masqué (trajet entre B et C) : recalcul efface la trame.
        db.calculerDistancesMarche(jid, sid, "2027-06-01")
        val apres = db.etapes(jid)
        assertEquals("[[45.9,6.1],[45.93,6.15]]", apres[1].trameJson)
        assertNull(apres[3].trameJson)
    }

    @Test
    fun insertSejourDeriveCoordsDuPaysConnu() {
        // Demande utilisateur : un pays choisi positionne les cartes par défaut.
        // Insertion sans coordonnées (cas de l'import JSON) : lat/lon/zoom
        // doivent être dérivés du pays via ListePays.
        val sid = db.insertSejour("Séjour Japon", "2027-06-01", "2027-06-02", "Japon", null, null, null)
        val s = db.sejour(sid)
        assertNotNull(s)
        assertEquals(36.6, s!!.lat!!, 0.001)
        assertEquals(138.2, s.lon!!, 0.001)
        assertEquals(5.0, s.zoom!!, 0.001)
    }

    @Test
    fun updateSejourDeriveCoordsDuPaysConnu() {
        // Pays connu « France » avec coordonnées null : les coords France
        // sont écrites (et non des null).
        val sid = db.insertSejour("S", "2027-06-01", "2027-06-02", null, null, null, null)
        db.updateSejour(sid, "S", "2027-06-01", "2027-06-02", "France", null, null, null)
        val s = db.sejour(sid)
        assertNotNull(s)
        assertEquals(46.6, s!!.lat!!, 0.001)
        assertEquals(2.4, s.lon!!, 0.001)
        assertEquals(6.0, s.zoom!!, 0.001)
    }

    @Test
    fun updateSejourPaysLibreInconnuEffaceLesCoords() {
        // Pays texte libre inconnu (« Eldorado ») : on ne dérive rien,
        // updateSejour doit bien ÉCRIRE null pour effacer d'anciennes
        // coordonnées qui ne correspondent plus au pays.
        val sid = db.insertSejour("S", "2027-06-01", "2027-06-02", "Japon", null, null, null)
        db.updateSejour(sid, "S", "2027-06-01", "2027-06-02", "Eldorado", null, null, null)
        val s = db.sejour(sid)
        assertNotNull(s)
        assertEquals("Eldorado", s!!.pays)
        assertNull(s.lat)
        assertNull(s.lon)
        assertNull(s.zoom)
    }

    @Test
    fun deleteEtapeEffaceLaTrameDuSegmentSuivant() {
        val sid = sejourMinimal()
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "A", "d", 45.9, 6.1, null)
        db.insertEtape(jid, "11:00", "B", "d", 45.93, 6.15, null)
        db.insertEtape(jid, "12:00", "C", "d", 46.0, 6.2, null)
        val lst = db.etapes(jid)
        db.setTrame(lst[1].id, "[[45.9,6.1],[45.93,6.15]]")
        db.setTrame(lst[2].id, "[[45.93,6.15],[46.0,6.2]]")
        // B supprimée : le segment A→C part désormais d'un autre point, la
        // trame mémorisée sur C est périmée.
        db.deleteEtape(lst[1].id)
        assertNull(db.etape(lst[1].id))
        assertNull(db.etape(lst[2].id)?.trameJson)
    }
}