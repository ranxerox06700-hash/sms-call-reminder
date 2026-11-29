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
    private val EXTRA_PERMISSIONS = arrayOf(
        Manifest.permission.READ_PHONE_STATE,
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO 
        else Manifest.permission.READ_EXTERNAL_STORAGE
    )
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

        // Sonnerie aléatoire
        switchRandomRingtone.isChecked = prefs.getBoolean("random_ringtone_enabled", false)
        switchRandomRingtone.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("random_ringtone_enabled", isChecked).apply()
            if (isChecked) {
                Toast.makeText(this, "✅ Sonnerie aléatoire activée", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Sonnerie aléatoire désactivée", Toast.LENGTH_SHORT).show()
            }
        }

        // Bouton de test avec debug complet
        btnTestRandomRingtone.setOnClickListener {
            Toast.makeText(this, "🔍 Vérification du dossier...", Toast.LENGTH_SHORT).show()
            
            // Vérifier les permissions
            val hasPhone = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
            val hasStorage = if (Build.VERSION.SDK_INT >= 33) {
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
            } else {
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            }
            
            Toast.makeText(this, "📱 Téléphone: ${if (hasPhone) "✅" else "❌"} | Stockage: ${if (hasStorage) "✅" else "❌"}", Toast.LENGTH_LONG).show()
            
            if (!hasPhone || !hasStorage) {
                Toast.makeText(this, "⚠️ Permissions manquantes, demande en cours...", Toast.LENGTH_LONG).show()
                ActivityCompat.requestPermissions(this, EXTRA_PERMISSIONS, 202)
                return@setOnClickListener
            }
            
            // Tester la lecture du dossier
            val dir = File(Environment.getExternalStorageDirectory(), "Ringtones/Random Ringtones")
            if (!dir.exists()) {
                Toast.makeText(this, "❌ Dossier introuvable: ${dir.absolutePath}", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            
            val files = dir.listFiles()?.filter { 
                it.isFile && (it.name.endsWith(".mp3", ignoreCase = true) || 
                             it.name.endsWith(".wav", ignoreCase = true) ||
                             it.name.endsWith(".ogg", ignoreCase = true))
            } ?: emptyList()
            
            if (files.isEmpty()) {
                Toast.makeText(this, "❌ Aucun fichier audio dans le dossier", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            
            Toast.makeText(this, "✅ ${files.size} fichier(s) trouvé(s) ! Lecture...", Toast.LENGTH_SHORT).show()
            
            val intent = Intent(this, RingtoneRandomizerService::class.java)
            intent.action = "START"
            startForegroundService(intent)
            
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                val stopIntent = Intent(this, RingtoneRandomizerService::class.java)
                stopIntent.action = "STOP"
                startService(stopIntent)
                Toast.makeText(this, "✅ Test terminé", Toast.LENGTH_SHORT).show()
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
