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
import android.provider.Telephony
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.example.reminder.R

class MainActivity : AppCompatActivity() {
    private val PERMISSIONS_REQUIRED = arrayOf(
        Manifest.permission.READ_SMS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.POST_NOTIFICATIONS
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
        val btnCheckNow = findViewById<Button>(R.id.btnCheckNow)
        val btnReset = findViewById<Button>(R.id.btnReset)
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

        btnTestSound.setOnClickListener {
            testRingtone?.stop()
            val uriString = prefs.getString("ringtone_uri", null)
            val uri = if (uriString != null) Uri.parse(uriString) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            testRingtone = RingtoneManager.getRingtone(this, uri)
            testRingtone?.play()
            Toast.makeText(this, "Son en cours de lecture...", Toast.LENGTH_SHORT).show()
        }

        btnChooseSound.setOnClickListener {
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choisir le son")
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            }
            ringtonePickerLauncher.launch(intent)
        }

        // Bouton Vérifier maintenant
        btnCheckNow.setOnClickListener {
            if (!checkPermissions()) {
                Toast.makeText(this, "Permissions refusées !", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            
            val smsCount = countUnreadSms()
            Toast.makeText(this, "📱 SMS non lus détectés : $smsCount", Toast.LENGTH_LONG).show()
        }

        btnReset.setOnClickListener {
            prefs.edit()
                .putLong("last_seen_sms", 0)
                .putLong("last_seen_call", 0)
                .apply()
            Toast.makeText(this, "✅ Détections réinitialisées !", Toast.LENGTH_LONG).show()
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
                val intent = Intent(this, ReminderService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
                Toast.makeText(this, "Service démarré", Toast.LENGTH_SHORT).show()
            }
            updateButtonState()
        }
    }

    private fun countUnreadSms(): Int {
        return try {
            val cursor = contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID),
                "${Telephony.Sms.READ} = 0",
                null,
                null
            )
            val count = cursor?.count ?: 0
            cursor?.close()
            count
        } catch (e: Exception) {
            -1
        }
    }

    private val ringtonePickerLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                prefs.edit().putString("ringtone_uri", uri.toString()).apply()
                Toast.makeText(this, "Son mis à jour !", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun checkPermissions(): Boolean = PERMISSIONS_REQUIRED.all {
        ActivityCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun isServiceRunning(): Boolean {
        val manager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        return manager.getRunningServices(Int.MAX_VALUE).any {
            ReminderService::class.java.name == it.service.className
        }
    }

    private fun updateButtonState() {
        if (isServiceRunning()) {
            btnToggle.text = "Arrêter le Service"
        } else {
            btnToggle.text = "Démarrer le Service"
        }
    }

    override fun onResume() {
        super.onResume()
        updateButtonState()
    }

    override fun onDestroy() {
        super.onDestroy()
        testRingtone?.stop()
    }
}
