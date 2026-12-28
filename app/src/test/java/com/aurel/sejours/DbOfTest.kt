package com.aurel.sejours

import android.content.Context
import android.content.ContextWrapper
import com.aurel.sejours.data.Db
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Tests unitaires du singleton [Db.of] (Robolectric : SQLite réel).
 *
 * L'instance est clé par **contexte application** : deux contextes
 * (même application) partagent le même helper, mais une application
 * différente en obtient un nouveau — cas de Robolectric où chaque test
 * possède sa propre Application.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DbOfTest {

    @Test
    fun deuxAppelsConsutatifsRenvoientLaMemeInstance() {
        val app = RuntimeEnvironment.getApplication()
        val premier = Db.of(app)
        val second = Db.of(app)
        assertSame("Db.of doit renvoyer l'instance unique", premier, second)
    }

    @Test
    fun unAutreContexteDeLaMemeApplicationPartageLInstance() {
        // Contexte « enfant » (à la place d'une Activity) : même
        // application ⇒ même instance.
        val app = RuntimeEnvironment.getApplication()
        val premier = Db.of(app)
        val contexteEnfant = object : ContextWrapper(app) {}
        assertSame(premier, Db.of(contexteEnfant))
    }

    @Test
    fun uneApplicationDifferenteCreeUneNouvelleInstance() {
        val app = RuntimeEnvironment.getApplication()
        val premier = Db.of(app)
        // Simule un « changement d'application » : un contexte dont
        // getApplicationContext() renvoie un objet distinct et stable.
        val autreApplication = object : ContextWrapper(app) {}
        val ctx = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = autreApplication
        }
        val second = Db.of(ctx)
        assertNotSame("application différente ⇒ nouvelle instance", premier, second)
        // Tant que l'application ne change pas, l'instance est stable.
        assertSame(second, Db.of(ctx))
    }

    @Test
    fun lInstancePartageeFonctionne() {
        // Le singleton doit rester un helper SQLite opérationnel.
        val db = Db.of(RuntimeEnvironment.getApplication())
        val id = db.insertSejour("S singleton", "2027-01-01", "2027-01-02", null, null, null, null)
        assertEquals("S singleton", db.sejour(id)?.nom)
        assertSame(db, Db.of(RuntimeEnvironment.getApplication()))
    }
}