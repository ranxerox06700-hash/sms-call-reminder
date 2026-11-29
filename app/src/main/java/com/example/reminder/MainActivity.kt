package com.example.reminder

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File

class MainActivity : AppCompatActivity() {
    private val PERMISSIONS_REQUIRED = arrayOf(Manifest.permission.POST_NOTIFICATIONS)
    private lateinit var prefs: SharedPreferences
    private lateinit var btnToggle: Button
    private var testRingtone: Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("ReminderPrefs", MODE_PRIVATE)

        val seekBar = findViewById<SeekBar>(R.id.seekBarInterval)
        val tvInterval = findViewById<TextView>(R.id.tvInterval)
        val btnTestSound = findViewById<Button>(R.id.btnTestSound)
        val btnChooseSound = findViewById<Button>(R.id.btnChooseSound)
        val btnSilenceConfig = findViewById<Button>(R.id.btnSilenceConfig)
        val btnToggle = findViewById<Button>(R.id.btnToggle)
        val switchRandomRingtone = findViewById<Switch>(R.id.switchRandomRingtone)
        val btnTestRandomRingtone = findViewById<Button>(R.id.btnTestRandomRingtone)
        this.btnToggle = btnToggle

        val savedInterval = prefs.getInt("interval", 1)
        seekBar.progress = savedInterval
        tvInterval.text = "$savedInterval minute(s)"

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvInterval.text = "$progress minute(s)"
                prefs.edit().putInt("interval", progress).apply()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnTestSound.setOnClickListener {
            testRingtone?.stop()
            val s = prefs.getString("ringtone_uri", null)
            val uri = if (!s.isNullOrEmpty()) Uri.parse(s) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            testRingtone = RingtoneManager.getRingtone(this, uri)
            testRingtone?.play()
            Toast.makeText(this, "Son en cours...", Toast.LENGTH_SHORT).show()
        }

        btnChooseSound.setOnClickListener {
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choisir le son")
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            }
            ringtonePickerLauncher.launch(intent)
        }

        btnSilenceConfig.setOnClickListener {
            startActivity(Intent(this, SilenceConfigActivity::class.java))
        }

        switchRandomRingtone.isChecked = prefs.getBoolean("random_ringtone_enabled", false)
        switchRandomRingtone.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("random_ringtone_enabled", isChecked).apply()
            if (isChecked) {
                Toast.makeText(this, "✅ Sonnerie aléatoire activée", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Sonnerie aléatoire désactivée", Toast.LENGTH_SHORT).show()
            }
        }

        btnTestRandomRingtone.setOnClickListener {
            // Vérifier l'accès à tous les fichiers (obligatoire sur Android 11+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (!Environment.isExternalStorageManager()) {
                    Toast.makeText(this, "⚠️ Activez 'Accès à tous les fichiers' dans les paramètres", Toast.LENGTH_LONG).show()
                    try {
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                            data = Uri.parse("package:$packageName")
                        }
                        startActivity(intent)
                    } catch (e: Exception) {
                        val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        startActivity(intent)
                    }
                    return@setOnClickListener
                }
            } else {
                // Android 10 et inférieur
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, "⚠️ Autorisez l'accès au stockage", Toast.LENGTH_LONG).show()
                    ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 202)
                    return@setOnClickListener
                }
            }
            
            // Vérifier le téléphone
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "⚠️ Autorisez l'accès au téléphone", Toast.LENGTH_LONG).show()
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_PHONE_STATE), 203)
                return@setOnClickListener
            }
            
            // Tout est OK, lancer le test
            val intent = Intent(this, RingtoneRandomizerService::class.java)
            intent.action = "START"
            startForegroundService(intent)
            Toast.makeText(this, "🎵 Test : sonnerie aléatoire pendant 5s", Toast.LENGTH_SHORT).show()
            
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                val stopIntent = Intent(this, RingtoneRandomizerService::class.java)
                stopIntent.action = "STOP"
                startService(stopIntent)
            }, 5000)
        }

        updateButtonState()
        btnToggle.setOnClickListener {
            if (isServiceRunning()) {
                stopService(Intent(this, ReminderService::class.java))
                Toast.makeText(this, "Service arrêté", Toast.LENGTH_SHORT).show()
            } else {
                if (!checkPermissions()) {
                    Toast.makeText(this, "Veuillez accepter les permissions", Toast.LENGTH_LONG).show()
                    ActivityCompat.requestPermissions(this, PERMISSIONS_REQUIRED, 101)
                    return@setOnClickListener
                }
                if (!hasNotificationAccess()) {
                    Toast.makeText(this, "Activez l'accès aux notifications", Toast.LENGTH_LONG).show()
                    openNotificationAccessSettings()
                    return@setOnClickListener
                }
                val intent = Intent(this, ReminderService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                Toast.makeText(this, "Service démarré", Toast.LENGTH_SHORT).show()
            }
            updateButtonState()
        }
    }

    private fun hasNotificationAccess(): Boolean {
        val cn = ComponentName(this, NotificationMonitor::class.java)
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        return flat != null && flat.contains(cn.flattenToString())
    }

    private fun openNotificationAccessSettings() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private val ringtonePickerLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                prefs.edit().putString("ringtone_uri", uri.toString()).apply()
                Toast.makeText(this, "Son mis à jour !", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun checkPermissions(): Boolean = PERMISSIONS_REQUIRED.all { 
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED 
    }
    
    private fun isServiceRunning(): Boolean {
        val manager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        return manager.getRunningServices(Int.MAX_VALUE).any { ReminderService::class.java.name == it.service.className }
    }
    
    private fun updateButtonState() {
        btnToggle.text = if (isServiceRunning()) "Arrêter le Service" else "Démarrer le Service"
    }
    
    override fun onResume() { super.onResume(); updateButtonState() }
    override fun onDestroy() { super.onDestroy(); testRingtone?.stop() }
}
