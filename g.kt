package com.nova.ai

import android.app.Activity
import android.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity

private const val BG = 0xFF0B0B12.toInt()
private const val CARD = 0xFF191924.toInt()
private const val MUTED = 0xFF9CA3AF.toInt()
private const val ACCENT = 0xFFA855F7.toInt()

class MainActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val prefs = getSharedPreferences("nova", MODE_PRIVATE)
        window.statusBarColor = BG; window.navigationBarColor = BG
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        fun card(c: Int, r: Int = 18) = GradientDrawable().apply { setColor(c); cornerRadius = r * dp }
        fun page() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20), px(20), px(20), px(32)) }
        fun LinearLayout.text(t: String, size: Float = 15f, color: Int = Color.WHITE) =
            TextView(context).also { it.text = t; it.textSize = size; it.setTextColor(color); it.setPadding(0, px(6), 0, px(6)); addView(it) }
        fun LinearLayout.tile() = LinearLayout(context).also {
            it.orientation = LinearLayout.VERTICAL; it.background = card(CARD); it.setPadding(px(16), px(10), px(16), px(10))
            addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
        }
        val home = page()
        val box = page()
        val past = page()
        fun label(t: String) { box.text(t, 13f, MUTED) }
        fun showHome() {
            home.removeAllViews()
            home.addView(TextView(this).apply {
                text = "N"; textSize = 48f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); elevation = 12 * dp
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFA855F7.toInt(), 0xFF4F46E5.toInt())).apply { shape = GradientDrawable.OVAL }
            }, LinearLayout.LayoutParams(px(128), px(128)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(12) })
            home.text("Nova", 30f).gravity = Gravity.CENTER
            home.text("Aapki apni phone assistant", 14f, MUTED).gravity = Gravity.CENTER
            val on = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.contains(packageName + "/") == true
            val mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            fun row(ok: Boolean, t: String, fix: () -> Unit) {
                val c = home.tile()
                c.text((if (ok) "✅  " else "⚠️  ") + t + if (ok) "" else "  →")
                if (!ok) c.setOnClickListener { fix() }
            }
            row(on, "Nova service") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            row(!prefs.getString("key", "").isNullOrEmpty(), "AI key") { openSetup() }
            row(mic, "Microphone") { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 1) }
            val tips = home.tile()
            tips.text("Bubble dabao aur bolo", 13f, MUTED)
            listOf("YouTube par Techno Gamers search karo", "WhatsApp kholo", "Einstein kaun the?").forEach { tips.text("“$it”") }
        }
        fun showPast() {
            past.removeAllViews()
            past.text("History", 24f)
            val list = JSONArray(prefs.getString("history", "[]"))
            if (list.length() == 0) past.text("Abhi koi command nahi", 15f, MUTED)
            for (n in list.length() - 1 downTo 0) past.tile().text(list.getString(n))
            past.addView(Button(this).apply { text = "History saaf karo"; setOnClickListener { prefs.edit().remove("history").apply(); showPast() } })
        }
        box.text("Setup", 24f)
        label("Provider")
        val spin = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("OpenRouter", "Gemini", "Grok"))
            setSelection(prefs.getInt("provider", 0))
        }
        box.addView(spin)
        label("API key")
        val key = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("key", ""))
        }
        box.addView(key)
        label("Model name (provider ki website se copy karo)")
        val model = EditText(this).apply { setSingleLine(); setText(prefs.getString("model", "openrouter/auto")) }
        box.addView(model)
        box.addView(Button(this).apply {
            text = "Save"
            setOnClickListener {
                prefs.edit().putInt("provider", spin.selectedItemPosition)
                    .putString("key", key.text.toString().trim()).putString("model", model.text.toString().trim()).apply()
                Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(Button(this).apply {
            text = "Test key / Model chuno"
            setOnClickListener {
                val base = listOf("https://openrouter.ai/api/v1", "https://generativelanguage.googleapis.com/v1beta/openai",
                    "https://api.x.ai/v1")[spin.selectedItemPosition]
                val k = key.text.toString().trim()
                val chosen = model.text.toString().trim()
                Toast.makeText(context, "Check ho raha hai…", Toast.LENGTH_SHORT).show()
                Thread {
                    try {
                        if (chosen.isNotEmpty()) {
                            val error = call(base + "/chat/completions", k, JSONObject().put("model", chosen)
                                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi"))).toString()).first
                            if (error == null) { runOnUiThread { alert("Key aur model dono sahi hain ✅ Ab Save dabao.") }; return@Thread }
                        }
                        val (error, text) = call(base + "/models", k, null)
                        if (error != null) throw Exception(error)
                        val data = JSONObject(text).getJSONArray("data")
                        val ids = Array(data.length()) { data.getJSONObject(it).getString("id").removePrefix("models/") }
                        runOnUiThread {
                            AlertDialog.Builder(this@MainActivity).setTitle("Model chuno, phir dobara Test karo")
                                .setItems(ids) { _, i -> model.setText(ids[i]) }.show()
                        }
                    } catch (e: Exception) { runOnUiThread { alert("Error: ${e.message}") } }
                }.start()
            }
        })
        label("Bolne ki bhasha")
        val langs = listOf("en-IN", "hi-IN")
        box.addView(Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Hinglish / English", "Hindi"))
            setSelection(langs.indexOf(prefs.getString("lang", "en-IN")))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: android.view.View?, i: Int, id: Long) { prefs.edit().putString("lang", langs[i]).apply() }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        })
        box.addView(Button(this).apply {
            text = "Mic, Call, Contacts permission do"
            setOnClickListener { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.CALL_PHONE, android.Manifest.permission.READ_CONTACTS), 1) }
        })
        box.addView(Switch(this).apply {
            text = "3D girl (bubble ki jagah)"; setTextColor(Color.WHITE); isChecked = prefs.getBoolean("girl", false)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("girl", on).apply() }
        })
        label("Girl ka size")
        box.addView(SeekBar(this).apply {
            max = 140; progress = prefs.getInt("size", 140) - 90
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) {}
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar) { prefs.edit().putInt("size", s.progress + 90).apply() }
            })
        })
        label("Character by Almighty (almighty.you), CC BY")
        box.addView(Button(this).apply {
            text = "Nova on/off (Accessibility settings)"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        val scroll = ScrollView(this)
        val tabs = LinearLayout(this)
        val names = listOf("Home", "Setup", "History")
        fun open(n: Int) {
            if (n == 0) showHome() else if (n == 2) showPast()
            scroll.removeAllViews(); scroll.addView(listOf(home, box, past)[n]); scroll.scrollTo(0, 0)
            for (i in 0..2) (tabs.getChildAt(i) as TextView).setTextColor(if (i == n) ACCENT else MUTED)
        }
        names.forEachIndexed { n, t ->
            tabs.addView(TextView(this).apply { text = t; textSize = 15f; gravity = Gravity.CENTER; setPadding(0, px(16), 0, px(16)); setOnClickListener { open(n) } },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BG)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f)); addView(tabs)
        })
        openSetup = { open(1) }
        for (i in 0 until box.childCount) (box.getChildAt(i) as? Button)?.takeIf { it !is CompoundButton }?.apply {
            isAllCaps = false; setTextColor(Color.WHITE); background = card(0xFF6D28D9.toInt(), 28)
            (layoutParams as LinearLayout.LayoutParams).topMargin = px(12)
        }
        refresh = { showHome() }
        open(0)
    }

    private var refresh: () -> Unit = {}
    private var openSetup: () -> Unit = {}
    override fun onResume() { super.onResume(); refresh() }
    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) { refresh() }

    private fun alert(t: String) { AlertDialog.Builder(this).setMessage(t).setPositiveButton("OK", null).show() }

    private fun call(url: String, key: String, body: String?): Pair<String?, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 30000
        c.setRequestProperty("Authorization", "Bearer " + key)
        if (body != null) {
            c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        if (c.responseCode >= 300) return "API ${c.responseCode}: " + (c.errorStream?.bufferedReader()?.readText()?.take(300) ?: "") to ""
        return null to c.inputStream.bufferedReader().readText()
    }
}
