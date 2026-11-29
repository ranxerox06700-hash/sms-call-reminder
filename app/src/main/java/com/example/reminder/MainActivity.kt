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
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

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
        val btnChooseSmsSound = findViewById<Button>(R.id.btnChooseSmsSound)
        val btnChooseCallSound = findViewById<Button>(R.id.btnChooseCallSound)
        val btnSilenceConfig = findViewById<Button>(R.id.btnSilenceConfig)
        btnToggle = findViewById<Button>(R.id.btnToggle)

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

        btnChooseSmsSound.setOnClickListener {
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choisir sonnerie SMS")
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                val current = prefs.getString("ringtone_sms_uri", null)
                if (current != null) putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current))
            }
            smsRingtonePickerLauncher.launch(intent)
        }

        btnChooseCallSound.setOnClickListener {
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choisir sonnerie Appels")
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                val current = prefs.getString("ringtone_call_uri", null)
                if (current != null) putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current))
            }
            callRingtonePickerLauncher.launch(intent)
        }

        btnSilenceConfig.setOnClickListener {
            startActivity(Intent(this, SilenceConfigActivity::class.java))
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

    private val smsRingtonePickerLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                prefs.edit().putString("ringtone_sms_uri", uri.toString()).apply()
                Toast.makeText(this, "✅ Sonnerie SMS enregistrée !", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val callRingtonePickerLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                prefs.edit().putString("ringtone_call_uri", uri.toString()).apply()
                Toast.makeText(this, "✅ Sonnerie Appels enregistrée !", Toast.LENGTH_SHORT).show()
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
        btnToggle.text = if (isServiceRunning()) "Arrêter le Service" else "Demarrer le Service"
    }
    
    override fun onResume() { super.onResume(); updateButtonState() }
    override fun onDestroy() { super.onDestroy(); testRingtone?.stop() }
}
