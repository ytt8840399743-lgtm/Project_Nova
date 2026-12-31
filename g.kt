package com.nova.ai

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MainActivity : Activity() {
    private val bg = 0xFF0B0F17.toInt()
    private val blue = 0xFF38BDF8.toInt()
    private val prefs by lazy { getSharedPreferences("nova", MODE_PRIVATE) }
    private val bases = listOf("https://openrouter.ai/api/v1", "https://generativelanguage.googleapis.com/v1beta/openai", "https://api.x.ai/v1")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun card(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(20).toFloat() }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12)) }
    private fun label(t: String, size: Float = 14f) = TextView(this).apply { text = t; textSize = size; setTextColor(Color.WHITE); setPadding(0, dp(10), 0, dp(4)) }
    private fun button(t: String, run: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; setTextColor(Color.WHITE); background = card(0xFF1D4ED8.toInt()); setOnClickListener { run() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    }

    override fun onStart() { super.onStart(); NovaService.inApp(true) }
    override fun onStop() { NovaService.inApp(false); super.onStop() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = bg; window.navigationBarColor = bg
        val chat = JSONArray(prefs.getString("chat", "[]"))
        val home = column()
        val orb = Orb(this).apply { setOnClickListener {
            NovaService.instance?.startLive() ?: startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } }
        home.addView(orb, LinearLayout.LayoutParams(-1, 0, 1.2f))
        home.addView(label("Tap the orb to talk").apply { gravity = Gravity.CENTER; alpha = .6f })
        val msgs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val list = ScrollView(this).apply { addView(msgs) }
        home.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        fun add(v: View, mine: Boolean = false) {
            msgs.addView(v, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8); gravity = if (mine) Gravity.END else Gravity.START })
            list.post { list.fullScroll(View.FOCUS_DOWN) }
        }
        fun bubble(mine: Boolean, t: String) = TextView(this).apply {
            text = t; textSize = 15f; setTextColor(Color.WHITE); setTextIsSelectable(true); setPadding(dp(14), dp(10), dp(14), dp(10))
            background = card(if (mine) 0xFF1D4ED8.toInt() else 0xFF182033.toInt()); add(this, mine)
        }
        fun actions(mine: Boolean, vararg items: Pair<String, () -> Unit>) {
            val row = LinearLayout(this)
            for ((name, run) in items) row.addView(label(name, 13f).apply { setTextColor(blue); setPadding(dp(8), dp(4), dp(8), dp(4)); setOnClickListener { run() } })
            add(row, mine)
        }
        fun copy(t: String) {
            (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Nova", t))
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
        }
        // Wikipedia se free images, source link ke saath
        fun pictures(topic: String) = Thread {
            try {
                val json = fetch("https://en.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=3&prop=pageimages&pithumbsize=600&gsrsearch=" + URLEncoder.encode(topic, "UTF-8")).bufferedReader().readText()
                val pages = JSONObject(json).getJSONObject("query").getJSONObject("pages")
                for (id in pages.keys()) {
                    val page = pages.getJSONObject(id)
                    val src = page.optJSONObject("thumbnail")?.getString("source") ?: continue
                    val bmp = fetch(src).use { BitmapFactory.decodeStream(it) } ?: continue
                    val title = page.getString("title")
                    runOnUiThread {
                        add(ImageView(this).apply { setImageBitmap(bmp); adjustViewBounds = true; maxWidth = dp(260) })
                        bubble(false, "$title · Wikipedia ↗").setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://en.wikipedia.org/?curid=$id"))) }
                    }
                }
            } catch (e: Exception) { }
        }.start()
        val input = EditText(this).apply { hint = "Ask Nova"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); maxLines = 4 }
        box0 = input
        var busy = false
        var render: () -> Unit = {}
        fun answer() {
            busy = true
            val wait = bubble(false, "Thinking…")
            val all = JSONArray().put(JSONObject().put("role", "system").put("content",
                "You are Nova, a warm research assistant. Reply in the user's language and script, clearly and naturally, and end with one short follow-up offer. If pictures would help, add a last line: IMG: <English topic>"))
            for (i in maxOf(0, chat.length() - 12) until chat.length()) all.put(chat.get(i))
            Thread {
                try {
                    val reply = Keys.use(prefs) { slot ->
                        val body = JSONObject().put("model", slot.model).put("messages", all).toString()
                        JSONObject(call(bases[slot.provider] + "/chat/completions", body, slot.key))
                            .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                    }
                    val topic = Regex("IMG:\\s*(.+)").find(reply)?.groupValues?.get(1)
                    val clean = reply.replace(Regex("IMG:.*"), "").trim()
                    runOnUiThread {
                        busy = false
                        chat.put(JSONObject().put("role", "assistant").put("content", clean))
                        prefs.edit().putString("chat", chat.toString()).apply()
                        render(); if (topic != null) pictures(topic.trim())
                    }
                } catch (e: Exception) { runOnUiThread { busy = false; wait.text = "Error: ${e.message}" } }
            }.start()
        }
        fun trim(from: Int) { while (chat.length() > from) chat.remove(chat.length() - 1) }
        render = {
            msgs.removeAllViews()
            for (i in 0 until chat.length()) {
                val m = chat.getJSONObject(i); val t = m.getString("content"); val mine = m.getString("role") == "user"
                bubble(mine, t)
                if (mine) actions(true, "✎ Edit" to { if (!busy) { input.setText(t); trim(i); render() } }, "⧉ Copy" to { copy(t) })
                else actions(false, "↻ Regenerate" to { if (!busy) { trim(i); render(); answer() } },
                    "🔊 Read" to { NovaService.instance?.speak(t) ?: Toast.makeText(this, "Turn Nova service on", Toast.LENGTH_SHORT).show() }, "⧉ Copy" to { copy(t) })
            }
        }
        render()
        fun send() {
            val q = input.text.toString().trim()
            if (q.isEmpty() || busy) return
            input.setText("")
            chat.put(JSONObject().put("role", "user").put("content", q)); render(); answer()
        }
        home.addView(LinearLayout(this).apply {
            background = card(0xFF182033.toInt()); setPadding(dp(10), 0, dp(6), 0)
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(label("🎤", 20f).apply { setPadding(dp(8), dp(10), dp(8), dp(10)); setOnClickListener {
                try {
                    startActivityForResult(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, "free_form")
                        .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, prefs.getString("lang", "en-IN")), 7)
                } catch (e: android.content.ActivityNotFoundException) { Toast.makeText(context, "Speech service not found", Toast.LENGTH_SHORT).show() }
            } })
            addView(label("➤", 22f).apply { setTextColor(blue); setPadding(dp(12), dp(10), dp(12), dp(10)); setOnClickListener { send() } })
        })

        val box = column()
        box.addView(label("Settings", 24f))
        box.addView(label("Provider (Gemini gives live voice)"))
        val spin = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("OpenRouter", "Gemini", "Grok"))
            setSelection(prefs.getInt("provider", 0))
        }
        box.addView(spin)
        box.addView(label("API key"))
        val key = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setText(prefs.getString("key", "")) }
        box.addView(key)
        box.addView(label("Model"))
        val model = EditText(this).apply { setSingleLine(); setText(prefs.getString("model", "openrouter/auto")) }
        box.addView(model)
        box.addView(label("Nova's voice"))
        val voices = listOf("Kore", "Aoede", "Puck", "Charon")
        val voice = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, voices)
            setSelection(maxOf(0, voices.indexOf(prefs.getString("voice", "Kore"))))
        }
        box.addView(voice)
        fun save() = prefs.edit().putInt("provider", spin.selectedItemPosition).putString("key", key.text.toString().trim())
            .putString("model", model.text.toString().trim()).putString("voice", voices[voice.selectedItemPosition]).apply()
        box.addView(button("Save") { save(); Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show() })
        box.addView(button("Test key / choose model") {
            save()
            Thread {
                try {
                    val data = JSONObject(call(bases[prefs.getInt("provider", 0)] + "/models", null)).getJSONArray("data")
                    val ids = Array(data.length()) { data.getJSONObject(it).getString("id").removePrefix("models/") }
                    runOnUiThread { AlertDialog.Builder(this).setTitle("Key works. Choose a model").setItems(ids) { _, i -> model.setText(ids[i]); save() }.show() }
                } catch (e: Exception) { runOnUiThread { AlertDialog.Builder(this).setMessage("Error: ${e.message}").show() } }
            }.start()
        })
        val langs = listOf("en-IN", "hi-IN")
        box.addView(label("Speaking language"))
        box.addView(Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Hinglish / English", "Hindi"))
            setSelection(maxOf(0, langs.indexOf(prefs.getString("lang", "en-IN"))))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) { prefs.edit().putString("lang", langs[i]).apply() }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        })
        for (n in 1..2) {
            box.addView(label("Backup key $n (used automatically if the one above fails)", 16f))
            val who = Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("OpenRouter", "Gemini", "Grok"))
                setSelection(prefs.getInt("provider$n", 0))
            }
            val k = EditText(this).apply { hint = "API key"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setText(prefs.getString("key$n", "")) }
            val m = EditText(this).apply { hint = "Model"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); setSingleLine(); setText(prefs.getString("model$n", "")) }
            box.addView(who); box.addView(k); box.addView(m)
            box.addView(button("Save backup $n") {
                prefs.edit().putInt("provider$n", who.selectedItemPosition).putString("key$n", k.text.toString().trim()).putString("model$n", m.text.toString().trim()).apply()
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            })
        }
        box.addView(button("Nova on/off (Accessibility)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        box.addView(button("Allow mic, calls and contacts") {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.CALL_PHONE, android.Manifest.permission.READ_CONTACTS), 1)
        })
        box.addView(button("Command history") {
            val h = JSONArray(prefs.getString("history", "[]"))
            AlertDialog.Builder(this).setTitle("History").setItems(Array(h.length()) { h.getString(h.length() - 1 - it) }, null)
                .setPositiveButton("Close", null).setNegativeButton("Clear") { _, _ -> prefs.edit().remove("history").apply() }.show()
        })
        box.addView(button("Clear chat") { while (chat.length() > 0) chat.remove(0); prefs.edit().remove("chat").apply(); msgs.removeAllViews() })

        val settings = ScrollView(this).apply { addView(box) }
        val holder = FrameLayout(this)
        val tabs = LinearLayout(this)
        fun open(n: Int) {
            holder.removeAllViews(); holder.addView(if (n == 0) home else settings)
            for (i in 0..1) (tabs.getChildAt(i) as TextView).setTextColor(if (i == n) blue else Color.GRAY)
        }
        listOf("Home", "Settings").forEachIndexed { n, t ->
            tabs.addView(label(t).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(14)); setOnClickListener { open(n) } }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(bg)
            addView(holder, LinearLayout.LayoutParams(-1, 0, 1f)); addView(tabs)
        })
        open(0)
    }

    private fun fetch(u: String) = URL(u).openConnection().apply { setRequestProperty("User-Agent", "NovaApp/1.0 (Android)") }.getInputStream()

    private var box0: EditText? = null

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (code == 7) data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { box0?.append(it) }
    }

    private fun call(url: String, body: String?, key: String = prefs.getString("key", "").orEmpty()): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 45000
        c.setRequestProperty("Authorization", "Bearer " + key)
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
        if (c.responseCode >= 300) throw Exception("API ${c.responseCode}: " + (c.errorStream?.bufferedReader()?.readText()?.take(200) ?: ""))
        return c.inputStream.bufferedReader().readText()
    }
}
