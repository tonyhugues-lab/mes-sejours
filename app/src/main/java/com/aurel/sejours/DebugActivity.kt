package com.aurel.sejours

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.aurel.sejours.databinding.ActivityDebugBinding

class DebugActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDebugBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDebugBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }
        DebugLog.i("UI", "ouverture du journal de debug")

        binding.btnCopier.setOnClickListener {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("journal-debug", DebugLog.text()))
            DebugLog.i("UI", "journal copié dans le presse-papiers")
            Toast.makeText(this, "Journal copié dans le presse-papiers", Toast.LENGTH_SHORT).show()
        }
        binding.btnEffacer.setOnClickListener {
            DebugLog.clear()
            DebugLog.i("UI", "journal effacé")
            rafraichir()
            Toast.makeText(this, "Journal effacé", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        rafraichir()
    }

    private fun rafraichir() {
        val txt = DebugLog.text().ifEmpty { "(aucune trace pour l'instant)" }
        binding.tvLogs.text = txt
        binding.scroll.post { binding.scroll.fullScroll(View.FOCUS_DOWN) }
    }
}