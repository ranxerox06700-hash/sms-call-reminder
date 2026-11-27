package com.example.reminder
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {
    private val PERMISSIONS_REQUIRED = arrayOf(
        Manifest.permission.READ_SMS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.POST_NOTIFICATIONS
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val seekBar = findViewById<SeekBar>(R.id.seekBarInterval)
        val tvInterval = findViewById<TextView>(R.id.tvInterval)
        val btnToggle = findViewById<Button>(R.id.btnToggle)

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { tvInterval.text = "$progress minutes" }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnToggle.setOnClickListener {
            val hasPermissions = PERMISSIONS_REQUIRED.all {
                ActivityCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
            }
            
            if (!hasPermissions) {
                Toast.makeText(this, "⚠️ Veuillez d'abord accepter TOUTES les permissions dans les paramètres", Toast.LENGTH_LONG).show()
                ActivityCompat.requestPermissions(this, PERMISSIONS_REQUIRED, 101)
                return@setOnClickListener
            }
            
            try {
                val intent = Intent(this, ReminderService::class.java).apply { putExtra("INTERVAL_MINUTES", seekBar.progress) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                Toast.makeText(this, "✅ Service démarré - Intervalle: ${seekBar.progress} min", Toast.LENGTH_LONG).show()
                finish()
            } catch (e: Exception) {
                Toast.makeText(this, "❌ Erreur: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
