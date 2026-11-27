package com.example.reminder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.example.reminder.R // <-- IMPORT EXPLICITE AJOUTÉ ICI

class MainActivity : AppCompatActivity() {
    private val PERMISSIONS_REQUIRED = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.READ_CALL_LOG, Manifest.permission.POST_NOTIFICATIONS)
    private lateinit var prefs: SharedPreferences
    private lateinit var btnToggle: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("ReminderPrefs", MODE_PRIVATE)

        val seekBar = findViewById<SeekBar>(R.id.seekBarInterval)
        val tvInterval = findViewById<TextView>(R.id.tvInterval)
        val btnChooseSound = findViewById<Button>(R.id.btnChooseSound)
        btnToggle = findViewById(R.id.btnToggle)

        val savedInterval = prefs.getInt("interval", 15)
        seekBar.progress = savedInterval
        tvInterval.text = "$savedInterval minutes"

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvInterval.text = "$progress minutes"
                prefs.edit().putInt("interval", progress).apply()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnChooseSound.setOnClickListener {
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choisir le son de rappel")
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            }
            ringtonePickerLauncher.launch(intent)
        }

        updateButtonState()

        btnToggle.setOnClickListener {
            if (isServiceRunning()) {
                stopService(Intent(this, ReminderService::class.java))
                Toast.makeText(this, "⏹️ Service arrêté", Toast.LENGTH_SHORT).show()
            } else {
                if (!checkPermissions()) {
                    Toast.makeText(this, "⚠️ Veuillez d'abord accepter TOUTES les permissions", Toast.LENGTH_LONG).show()
                    ActivityCompat.requestPermissions(this, PERMISSIONS_REQUIRED, 101)
                    return@setOnClickListener
                }
                val intent = Intent(this, ReminderService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                Toast.makeText(this, "✅ Service démarré", Toast.LENGTH_SHORT).show()
            }
            updateButtonState()
        }
    }

    private val ringtonePickerLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                prefs.edit().putString("ringtone_uri", uri.toString()).apply()
                Toast.makeText(this, "🔔 Son mis à jour !", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun checkPermissions(): Boolean = PERMISSIONS_REQUIRED.all { ActivityCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    private fun isServiceRunning(): Boolean {
        val manager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        return manager.getRunningServices(Int.MAX_VALUE).any { ReminderService::class.java.name == it.service.className }
    }

    private fun updateButtonState() {
        if (isServiceRunning()) {
            btnToggle.text = "⏹️ Arrêter le Service"
            btnToggle.setBackgroundColor(getColor(android.R.color.holo_red_light))
        } else {
            btnToggle.text = "▶️ Démarrer le Service"
            btnToggle.setBackgroundColor(getColor(android.R.color.holo_green_light))
        }
    }

    override fun onResume() {
        super.onResume()
        updateButtonState()
    }
}
