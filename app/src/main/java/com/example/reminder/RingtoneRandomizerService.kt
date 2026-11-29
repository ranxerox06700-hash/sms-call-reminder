package com.example.reminder

import android.app.*
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.util.Log
import java.io.File

class RingtoneRandomizerService : Service() {
    private var player: MediaPlayer? = null
    private val channelId = "ringtone_randomizer"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "START" -> {
                Log.d("RingtoneService", "🎲 Démarrage sonnerie aléatoire")
                startForeground(42, buildNotification())
                playRandomRingtone()
            }
            "STOP" -> {
                Log.d("RingtoneService", "🛑 Arrêt sonnerie")
                stopPlaying()
                stopForeground(true)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun playRandomRingtone() {
        try {
            val files = findRandomRingtoneFiles()
            if (files.isEmpty()) {
                Log.e("RingtoneService", "❌ Aucun fichier audio trouvé dans le dossier")
                return
            }
            
            val chosen = files.random()
            Log.d("RingtoneService", "🎵 Sonnerie choisie : ${chosen.name}")
            
            stopPlaying()
            
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setLegacyStreamType(AudioManager.STREAM_RING)
                        .build()
                )
                setDataSource(this@RingtoneRandomizerService, Uri.fromFile(chosen))
                isLooping = true
                setVolume(1.0f, 1.0f)
                prepare()
                start()
            }
            Log.d("RingtoneService", "✅ Lecture démarrée avec succès")
        } catch (e: Exception) {
            Log.e("RingtoneService", "Erreur lecture sonnerie", e)
        }
    }

    private fun findRandomRingtoneFiles(): List<File> {
        val extensions = listOf(".mp3", ".wav", ".ogg", ".m4a", ".aac", ".flac")
        val candidates = mutableListOf<File>()
        
        // Chemins exacts trouvés + variantes orthographiques
        val possiblePaths = listOf(
            File(Environment.getExternalStorageDirectory(), "Ringtones/Random Ringtones"),
            File(Environment.getExternalStorageDirectory(), "Ringtones/Random Ringstones"),
            File(Environment.getExternalStorageDirectory(), "Random Ringtones"),
            File(Environment.getExternalStorageDirectory(), "Random Ringstones")
        )
        
        for (dir in possiblePaths) {
            if (dir.exists() && dir.isDirectory) {
                Log.d("RingtoneService", "📂 Dossier trouvé : ${dir.absolutePath}")
                dir.listFiles()?.filter { 
                    it.isFile && extensions.any { ext -> it.name.endsWith(ext, ignoreCase = true) }
                }?.let { 
                    candidates.addAll(it)
                    Log.d("RingtoneService", "📊 ${it.size} fichier(s) audio trouvé(s) ici")
                }
            }
        }
        
        return candidates
    }

    private fun stopPlaying() {
        try {
            player?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
            player = null
        } catch (e: Exception) {
            Log.e("RingtoneService", "Erreur arrêt", e)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopPlaying()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val c = NotificationChannel(channelId, "Sonnerie aléatoire", NotificationManager.IMPORTANCE_LOW)
            c.setSound(null, null)
            c.enableVibration(false)
            getSystemService(NotificationManager::class.java).createNotificationChannel(c)
        }
    }

    private fun buildNotification(): Notification {
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, channelId) else Notification.Builder(this)
        return b.setContentTitle("🎲 Sonnerie aléatoire active")
            .setContentText("Prêt pour le prochain appel")
            .setSmallIcon(R.drawable.ic_bell)
            .setOngoing(true)
            .build()
    }
}
