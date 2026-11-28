package com.example.reminder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import com.example.reminder.R

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var btnToggle: Button
    private lateinit var tvAccess: TextView
    private var testRingtone: Ringtone? = null
    private var running = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("ReminderPrefs", MODE_PRIVATE)

        tvAccess = findViewById(R.id.tvAccess)
        val seek = findViewById<SeekBar>(R.id.seekBarInterval)
        val tvInterval = findViewById<TextView>(R.id.tvInterval)
        btnToggle = findViewById(R.id.btnToggle)

        val saved = prefs.getInt("interval", 5).coerceAtLeast(1)
        seek.progress = saved
        tvInterval.text = "$saved minute(s)"

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                val v = p.coerceAtLeast(1)
                tvInterval.text = "$v minute(s)"
                prefs.edit().putInt("interval", v).apply()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        findViewById<Button>(R.id.btnNotifAccess).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnTestSound).setOnClickListener {
            testRingtone?.stop()
            val s = prefs.getString("ringtone_uri", null)
            val uri = if (!s.isNullOrEmpty()) Uri.parse(s)
                      else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            testRingtone = RingtoneManager.getRingtone(this, uri)
            testRingtone?.play()
        }

        findViewById<Button>(R.id.btnChooseSound).setOnClickListener {
            val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choisir le son")
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            }
            picker.launch(i)
        }

        btnToggle.setOnClickListener {
            if (running) {
                stopService(Intent(this, ReminderService::class.java))
                running = false
                Toast.makeText(this, "Rappel arrêté", Toast.LENGTH_SHORT).show()
            } else {
                if (!hasAccess()) {
                    Toast.makeText(this, "Autorisez d'abord l'accès aux notifications", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    return@setOnClickListener
                }
                if (Build.VERSION.SDK_INT >= 33 &&
                    ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                }
                val i = Intent(this, ReminderService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
                running = true
                Toast.makeText(this, "Rappel démarré", Toast.LENGTH_SHORT).show()
            }
            updateToggle()
        }
        updateToggle()
    }

    private val picker = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val uri = r.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                prefs.edit().putString("ringtone_uri", uri.toString()).apply()
                Toast.makeText(this, "Son enregistré", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun hasAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun updateToggle() {
        btnToggle.text = if (running) "Arrêter le rappel" else "2. Démarrer le rappel"
    }

    override fun onResume() {
        super.onResume()
        tvAccess.text = if (hasAccess()) "Accès notifications : OK ✅" else "Accès notifications : À AUTORISER ⚠️"
    }

    override fun onDestroy() {
        super.onDestroy()
        testRingtone?.stop()
    }
}
