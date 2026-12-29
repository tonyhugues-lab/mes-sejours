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
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Tests unitaires de l'aller-retour export/import JSON (Robolectric :
 * Base64 + SQLite réels).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SejourJsonTest {

    private lateinit var db: Db
    private lateinit var filesDir: File

    @Before
    fun setup() {
        val ctx = RuntimeEnvironment.getApplication()
        db = Db(ctx)
        filesDir = ctx.filesDir
    }

    private fun b64(bytes: ByteArray) =
        android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)

    /** Crée un séjour complet : doc avec fichier, journée avec couverture + trace,
     *  étape liée au doc avec trajet/rang. Renvoie (sid, jid, did, octets doc, octets cov). */
    private fun creerSejourComplet(nom: String = "Test"): Triple<Long, Long, Long> {
        val sid = db.insertSejour(nom, "2027-05-01", "2027-05-02", "Test", null, null, null)
        val dirDocs = File(filesDir, "docs/$sid").apply { mkdirs() }
        val f = File(dirDocs, "img.png")
        f.writeBytes(byteArrayOf(1, 2, 3, 4))
        val did = db.insertDocument(
            sid, "DocTest", DocumentType.VISITE, null, null,
            f.absolutePath, "notes", 1.5, 2.5, null, null
        )
        val dirCov = File(filesDir, "couvertures").apply { mkdirs() }
        val cov = File(dirCov, "c.jpg")
        cov.writeBytes(byteArrayOf(9, 8, 7))
        val jid = db.insertJournee(
            sid, "2027-05-01", "J1",
            "Départ", 1.0, 2.0, "Arrivée", 3.0, 4.0,
            cov.absolutePath, "[{\"id\":1,\"de\":[1,2],\"arr\":[3,4],\"pts\":[[1,2],[3,4]]}]"
        )
        db.insertEtape(
            jid, "10:00", "Lieu", "desc", 1.0, 2.0, did,
            "11:00", 0.5, 1.0, "{\"de\":[1,2],\"arr\":[3,4]}"
        )
        return Triple(sid, jid, did)
    }

    @Test
    fun importFichierQuiNonExportLeveErreur() {
        try {
            SejourJson.importJson(db, """{"foo": 1}""", filesDir)
            throw AssertionError("un JSON sans séjour doit être refusé")
        } catch (expected: IllegalArgumentException) {
            // attendu
        }
    }

    @Test
    fun allerRetourChampsOptionnelsRestentNull() {
        val sid = db.insertSejour("Minimal", "2027-07-01", "2027-07-02", null, null, null, null)
        val jid = db.insertJournee(sid, "2027-07-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "Lieu", "desc", null, null, null)
        val json = SejourJson.exportJson(db, sid, filesDir)
        db.deleteSejour(sid)
        SejourJson.importJson(db, json, filesDir)
        val sid2 = db.sejours().first { it.nom == "Minimal" }.id
        val e = db.etapes(db.journees(sid2).first().id).first()
        assertNull(e.lien)
        assertNull(e.trajetJson)
        assertNull(db.journee(db.journees(sid2).first().id)?.traceJson)
    }

    @Test
    fun exportImportConserveLienEtape() {
        val sid = db.insertSejour("Lien", "2027-06-01", "2027-06-02", null, null, null, null)
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "Lieu", "desc", null, null, null, lien = "https://example.org/x")
        val json = SejourJson.exportJson(db, sid, filesDir)
        assertTrue(json.contains("\"lien\""))
        db.deleteSejour(sid)
        SejourJson.importJson(db, json, filesDir)
        val sid2 = db.sejours().first { it.nom == "Lien" }.id
        val j2 = db.journees(sid2).first()
        assertEquals("https://example.org/x", db.etapes(j2.id).first().lien)
    }

    @Test
    fun exportImportConserveDistanceMarche() {
        val sid = db.insertSejour("Marche", "2027-06-01", "2027-06-02", null, null, null, null)
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "A", "d", 45.9, 6.1, null)
        db.insertEtape(jid, "11:00", "B", "d", 45.93, 6.15, null)
        assertEquals(1, db.calculerDistancesMarche(jid, sid, "2027-06-01"))
        val json = SejourJson.exportJson(db, sid, filesDir)
        assertTrue(json.contains("\"marche_m\""))
        db.deleteSejour(sid)
        SejourJson.importJson(db, json, filesDir)
        val sid2 = db.sejours().first { it.nom == "Marche" }.id
        val lst = db.etapes(db.journees(sid2).first().id)
        assertNull(lst[0].marcheM)
        assertNotNull(lst[1].marcheM)
    }

    @Test
    fun exportImportConserveTrame() {
        val sid = db.insertSejour("Trame", "2027-06-01", "2027-06-02", null, null, null, null)
        val jid = db.insertJournee(sid, "2027-06-01", "J1", null, null, null, null, null, null, null, null)
        db.insertEtape(jid, "10:00", "A", "d", 45.9, 6.1, null)
        db.insertEtape(jid, "11:00", "B", "d", 45.93, 6.15, null)
        assertEquals(1, db.calculerDistancesMarche(jid, sid, "2027-06-01"))
        val e2 = db.etapes(jid)[1]
        val trame = "[[45.9,6.1],[45.915,6.125],[45.93,6.15]]"
        db.setTrame(e2.id, trame)
        val json = SejourJson.exportJson(db, sid, filesDir)
        assertTrue(json.contains("\"trame_json\""))
        db.deleteSejour(sid)
        SejourJson.importJson(db, json, filesDir)
        val sid2 = db.sejours().first { it.nom == "Trame" }.id
        val lst = db.etapes(db.journees(sid2).first().id)
        assertNull(lst[0].trameJson)
        assertEquals(trame, lst[1].trameJson)
    }

    @Test
    fun exportInclutCouverturesTracesEtFichiers() {
        val (sid, _, _) = creerSejourComplet()
        val sj = JSONObject(SejourJson.exportJson(db, sid, filesDir))
            .getJSONObject("sejour")

        // Document : nom + fichier embarqué.
        val doc = sj.getJSONArray("documents").getJSONObject(0)
        assertEquals("DocTest", doc.getString("nom"))
        assertEquals(b64(byteArrayOf(1, 2, 3, 4)), doc.getString("fichier_b64"))

        // Journée : couverture + tracé.
        val j = sj.getJSONArray("journees").getJSONObject(0)
        assertEquals(b64(byteArrayOf(9, 8, 7)), j.getString("couverture_b64"))
        assertNotNull(j.getString("trace_json"))

        // Étape : lien document, trajet, rang, heure de fin.
        val e = j.getJSONArray("etapes").getJSONObject(0)
        assertEquals("DocTest", e.getString("document"))
        assertEquals("{\"de\":[1,2],\"arr\":[3,4]}", e.getString("trajet_json"))
        assertEquals(0.5, e.getDouble("rang"), 0.0001)
        assertEquals("11:00", e.getString("heure_fin"))
    }

    @Test
    fun importReconstruitTout() {
        val (sid, _, _) = creerSejourComplet("Src")
        val texte = SejourJson.exportJson(db, sid, filesDir)

        val sid2 = SejourJson.importJson(db, texte, filesDir)
        assertTrue(sid2 > 0)

        // Document recréé avec son fichier écrit sur le disque.
        val docs = db.documents(sid2)
        val doc = docs.firstOrNull { it.nom == "DocTest" }
        assertNotNull(doc)
        val f = doc!!.fichier?.let { File(it) }
        assertNotNull(f)
        assertTrue(f!!.exists())
        assertArrayEqualsBytes(byteArrayOf(1, 2, 3, 4), f.readBytes())
        assertEquals(1.5, doc.lat!!, 0.0001)

        // Journée : trace conservée, couverture réécrite.
        val j = db.journees(sid2).first()
        assertNotNull(j.traceJson)
        val cov = j.couverture?.let { File(it) }
        assertNotNull(cov)
        assertTrue(cov!!.exists())

        // Étape : liée au document par nom, trajet + rang conservés.
        val e = db.etapes(j.id).first()
        assertNotNull(e.documentId)
        assertEquals("{\"de\":[1,2],\"arr\":[3,4]}", e.trajetJson)
        assertEquals(0.5, e.rang!!, 0.0001)
        assertEquals("11:00", e.heureFin)
    }

    @Test
    fun importFusionAvecSejourCible() {
        val (sid, _, _) = creerSejourComplet("Cible")
        // Un second séjour cible doit exister pour la fusion.
        db.insertSejour("Autre", "2027-01-01", "2027-01-02", null, null, null, null)

        val texte = SejourJson.exportJson(db, sid, filesDir)
        val o = JSONObject(texte)
        o.put("sejour_cible", "Cible")
        val sidFusion = SejourJson.importJson(db, o.toString(), filesDir)
        assertEquals(sid, sidFusion)
        // Pas de doublon de journée : fusion par date.
        assertEquals(1, db.journees(sid).size)
    }

    private fun assertArrayEqualsBytes(a: ByteArray, b: ByteArray) {
        assertTrue(a.size == b.size && a.contentEquals(b))
    }

}
