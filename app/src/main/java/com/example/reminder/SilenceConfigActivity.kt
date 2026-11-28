package com.example.reminder

import android.app.TimePickerDialog
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class SilenceConfigActivity : AppCompatActivity() {
    private lateinit var prefs: SharedPreferences
    private val days = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
    private val checkBoxes = mutableListOf<CheckBox>()
    private val startButtons = mutableListOf<Button>()
    private val endButtons = mutableListOf<Button>()
    private val startTimes = IntArray(7) { 22 * 60 }
    private val endTimes = IntArray(7) { 7 * 60 }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_silence_config)
        prefs = getSharedPreferences("ReminderPrefs", MODE_PRIVATE)
        
        checkBoxes.addAll(listOf(
            findViewById(R.id.cbMonday), findViewById(R.id.cbTuesday), findViewById(R.id.cbWednesday),
            findViewById(R.id.cbThursday), findViewById(R.id.cbFriday), findViewById(R.id.cbSaturday), findViewById(R.id.cbSunday)
        ))
        startButtons.addAll(listOf(
            findViewById(R.id.btnMondayStart), findViewById(R.id.btnTuesdayStart), findViewById(R.id.btnWednesdayStart),
            findViewById(R.id.btnThursdayStart), findViewById(R.id.btnFridayStart), findViewById(R.id.btnSaturdayStart), findViewById(R.id.btnSundayStart)
        ))
        endButtons.addAll(listOf(
            findViewById(R.id.btnMondayEnd), findViewById(R.id.btnTuesdayEnd), findViewById(R.id.btnWednesdayEnd),
            findViewById(R.id.btnThursdayEnd), findViewById(R.id.btnFridayEnd), findViewById(R.id.btnSaturdayEnd), findViewById(R.id.btnSundayEnd)
        ))
        
        loadSettings()
        for (i in 0 until 7) {
            startButtons[i].setOnClickListener { showTimePicker(i, true) }
            endButtons[i].setOnClickListener { showTimePicker(i, false) }
        }
        findViewById<Button>(R.id.btnSave).setOnClickListener { saveSettings() }
    }
    
    private fun loadSettings() {
        for (i in 0 until 7) {
            val day = days[i]
            checkBoxes[i].isChecked = prefs.getBoolean("silence_enabled_$day", false)
            startTimes[i] = prefs.getInt("silence_start_$day", 22 * 60)
            endTimes[i] = prefs.getInt("silence_end_$day", 7 * 60)
            updateButtonText(i)
        }
    }
    
    private fun saveSettings() {
        val editor = prefs.edit()
        for (i in 0 until 7) {
            val day = days[i]
            editor.putBoolean("silence_enabled_$day", checkBoxes[i].isChecked)
            editor.putInt("silence_start_$day", startTimes[i])
            editor.putInt("silence_end_$day", endTimes[i])
        }
        editor.apply()
        Toast.makeText(this, "✅ Paramètres enregistrés !", Toast.LENGTH_SHORT).show()
        finish()
    }
    
    private fun showTimePicker(dayIndex: Int, isStart: Boolean) {
        val currentTime = if (isStart) startTimes[dayIndex] else endTimes[dayIndex]
        TimePickerDialog(this, { _, hour, minute ->
            if (isStart) startTimes[dayIndex] = hour * 60 + minute else endTimes[dayIndex] = hour * 60 + minute
            updateButtonText(dayIndex)
        }, currentTime / 60, currentTime % 60, true).show()
    }
    
    private fun updateButtonText(dayIndex: Int) {
        startButtons[dayIndex].text = String.format("Début: %02d:%02d", startTimes[dayIndex] / 60, startTimes[dayIndex] % 60)
        endButtons[dayIndex].text = String.format("Fin: %02d:%02d", endTimes[dayIndex] / 60, endTimes[dayIndex] % 60)
    }
}
