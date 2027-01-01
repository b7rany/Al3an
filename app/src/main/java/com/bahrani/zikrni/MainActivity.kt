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
    private lateinit var adhkarSpinner: Spinner
    private var adhkar: List<String> = emptyList()
    private var initialSelection = true

    companion object {
        private const val REQUEST_ADHKAR_DOCUMENT = 41
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        zikrInput = findViewById(R.id.etZikr)
        durationInput = findViewById(R.id.etDuration)
        intervalInput = findViewById(R.id.etInterval)
        adhkarSpinner = findViewById(R.id.spAdhkar)

        val prefs = getSharedPreferences("zikrni_settings", MODE_PRIVATE)
        val savedZikr = prefs.getString("zikr", "أستغفر الله العظيم وأتوب إليه")
            ?: "أستغفر الله العظيم وأتوب إليه"
        zikrInput.setText(savedZikr)
        durationInput.setText(prefs.getInt("duration", 5).toString())
        intervalInput.setText(prefs.getInt("interval", 10).toString())
        refreshAdhkar(savedZikr)

        findViewById<Button>(R.id.btnChooseAdhkarFile).setOnClickListener {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            startActivityForResult(picker, REQUEST_ADHKAR_DOCUMENT)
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

    private fun refreshAdhkar(selectedText: String? = null) {
        adhkar = DhikrSource.load(this).ifEmpty { listOf("أستغفر الله العظيم وأتوب إليه") }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, adhkar).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        adhkarSpinner.adapter = adapter
        val savedIndex = selectedText?.let { adhkar.indexOf(it) } ?: -1
        if (savedIndex >= 0) adhkarSpinner.setSelection(savedIndex)
        initialSelection = true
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
    }

    @Deprecated("Deprecated in Android API; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_ADHKAR_DOCUMENT || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val flags = data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
            contentResolver.takePersistableUriPermission(uri, flags)
            DhikrSource.saveDocument(this, uri)
            refreshAdhkar()
            Toast.makeText(this, "تم اعتماد ملف الأذكار. كل سطر يمثل ذكراً مستقلاً.", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(this, "تعذر فتح الملف. اختر ملفاً نصياً بصيغة TXT.", Toast.LENGTH_LONG).show()
        }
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
            .putString("zikr", zikr).putInt("duration", duration).putInt("interval", interval).apply()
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
