package com.bahrani.zikrni

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var zikrInput: EditText
    private lateinit var durationInput: EditText
    private lateinit var intervalInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        zikrInput = findViewById(R.id.etZikr)
        durationInput = findViewById(R.id.etDuration)
        intervalInput = findViewById(R.id.etInterval)

        val prefs = getSharedPreferences("zikrni_settings", MODE_PRIVATE)
        val savedZikr = prefs.getString("zikr", "أستغفر الله العظيم وأتوب إليه")
            ?: "أستغفر الله العظيم وأتوب إليه"
        zikrInput.setText(savedZikr)
        durationInput.setText(prefs.getInt("duration", 5).toString())
        intervalInput.setText(prefs.getInt("interval", 10).toString())

        val adhkarSpinner = findViewById<Spinner>(R.id.spAdhkar)
        val adhkar = loadAdhkar().ifEmpty { listOf("أستغفر الله العظيم وأتوب إليه") }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, adhkar).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        adhkarSpinner.adapter = adapter
        val savedIndex = adhkar.indexOf(savedZikr)
        if (savedIndex >= 0) adhkarSpinner.setSelection(savedIndex)
        var initialSelection = true
        adhkarSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (initialSelection) {
                    initialSelection = false
                    return
                }
                zikrInput.setText(adhkar[position])
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        findViewById<Button>(R.id.btnPermission).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")))
            } else {
                Toast.makeText(this, "صلاحية العرض العائم مفعّلة", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnStart).setOnClickListener { startWidget() }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            stopService(Intent(this, FloatingWidgetService::class.java))
            Toast.makeText(this, "تم طلب إيقاف الذكر العائم", Toast.LENGTH_SHORT).show()
        }

        requestNotificationPermissionIfNeeded()
    }

    private fun loadAdhkar(): List<String> {
        return try {
            assets.open("adhkar.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .filter { isSuitableDhikrLine(it) }
                    .toList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun isSuitableDhikrLine(line: String): Boolean {
        val normalized = line.replace("ـ", "").lowercase()
        val disallowedTerms = listOf(
            "لعن", "الروافض", "الشيعه", "الشيعة", "الحوث", "المتحوث",
            "الزنابيل", "يسب الصحابه", "يسب الصحابة", "يطعن بعرض",
            "يقاتل اهل السنه", "يقاتل أهل السنة"
        )
        return disallowedTerms.none { normalized.contains(it) }
    }

    private fun startWidget() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "امنح صلاحية الظهور فوق التطبيقات أولاً", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")))
            return
        }

        val zikr = zikrInput.text.toString().trim()
        val duration = durationInput.text.toString().toIntOrNull() ?: 5
        val interval = intervalInput.text.toString().toIntOrNull() ?: 10
        if (zikr.isBlank() || duration !in 1..3600 || interval !in 1..1440) {
            Toast.makeText(this, "تحقق من النص والمدة والفاصل الزمني", Toast.LENGTH_LONG).show()
            return
        }

        getSharedPreferences("zikrni_settings", MODE_PRIVATE).edit()
            .putString("zikr", zikr)
            .putInt("duration", duration)
            .putInt("interval", interval)
            .apply()

        val intent = Intent(this, FloatingWidgetService::class.java).apply {
            action = FloatingWidgetService.ACTION_START
            putExtra(FloatingWidgetService.EXTRA_TEXT, zikr)
            putExtra(FloatingWidgetService.EXTRA_DURATION, duration)
            putExtra(FloatingWidgetService.EXTRA_INTERVAL, interval)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
        Toast.makeText(this, "بدأت خدمة الذكر العائم", Toast.LENGTH_SHORT).show()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 40)
        }
    }
}
