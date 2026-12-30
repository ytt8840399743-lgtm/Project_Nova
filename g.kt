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
        val home = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), px(8), px(14), px(8)) }
        val sky = Sky(this, prefs.getInt("theme", 0))
        val box = page()
        val past = page()
        fun label(t: String) { box.text(t, 13f, MUTED) }
        val chat = JSONArray(prefs.getString("chat", "[]"))
        val girlView = android.webkit.WebView(this).apply {
            setBackgroundColor(0); settings.javaScriptEnabled = true
            loadDataWithBaseURL("https://nova.local/", GIRL.replace("__T__", prefs.getInt("theme", 0).toString()), "text/html", "utf-8", null)
        }
        home.addView(girlView, LinearLayout.LayoutParams(-1, 0, 1.1f))
        val msgs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val list = ScrollView(this).apply { addView(msgs) }
        home.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        fun bubble(mine: Boolean, t: String): TextView {
            val v = TextView(this).apply {
                text = t; textSize = 15f; setTextColor(Color.WHITE); setTextIsSelectable(true)
                background = card(if (mine) 0xE66D28D9.toInt() else 0xD9191924.toInt()); setPadding(px(14), px(10), px(14), px(10))
            }
            msgs.addView(v, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8); gravity = if (mine) Gravity.END else Gravity.START })
            list.post { list.fullScroll(android.view.View.FOCUS_DOWN) }
            return v
        }
        fun loadChat() {
            msgs.removeAllViews()
            if (chat.length() == 0) bubble(false, "Assalamualaikum! Main Nova hoon. Kuch bhi poochiye ✨")
            for (i in 0 until chat.length()) chat.getJSONObject(i).let { bubble(it.getString("role") == "user", it.getString("content")) }
        }
        val input = EditText(this).apply { hint = "Nova se poochiye…"; setTextColor(Color.WHITE); setHintTextColor(MUTED); maxLines = 4 }
        var busy = false
        fun send() {
            val q = input.text.toString().trim()
            if (q.isEmpty() || busy) return
            busy = true; input.setText("")
            chat.put(JSONObject().put("role", "user").put("content", q)); bubble(true, q)
            val wait = bubble(false, "…")
            val all = JSONArray().put(JSONObject().put("role", "system").put("content", "You are Nova, a warm helpful assistant. Reply in the user's language and script."))
            for (i in maxOf(0, chat.length() - 12) until chat.length()) all.put(chat.get(i))
            val base = listOf("https://openrouter.ai/api/v1", "https://generativelanguage.googleapis.com/v1beta/openai", "https://api.x.ai/v1")[prefs.getInt("provider", 0)]
            val body = JSONObject().put("model", prefs.getString("model", "openrouter/auto")).put("messages", all).toString()
            val key = prefs.getString("key", "") ?: ""
            Thread {
                val answer = try {
                    val (error, text) = call("$base/chat/completions", key, body)
                    if (error != null) throw Exception(error)
                    JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                } catch (e: Exception) { runOnUiThread { busy = false; wait.text = "Error: ${e.message}" }; return@Thread }
                runOnUiThread {
                    busy = false; wait.text = answer
                    chat.put(JSONObject().put("role", "assistant").put("content", answer))
                    prefs.edit().putString("chat", chat.toString()).apply()
                }
            }.start()
        }
        home.addView(LinearLayout(this).apply {
            background = card(0xE6191924.toInt(), 28); setPadding(px(10), 0, px(6), 0)
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply { text = "➤"; textSize = 24f; setTextColor(ACCENT); setPadding(px(12), px(10), px(12), px(10)); setOnClickListener { send() } })
        })
        fun showHome() {}
        loadChat()
        fun showPast() {
            past.removeAllViews()
            past.text("History", 24f)
            past.addView(Button(this).apply { text = "Chat saaf karo"; setOnClickListener { while (chat.length() > 0) chat.remove(0); prefs.edit().remove("chat").apply(); loadChat() } })
            val list = JSONArray(prefs.getString("history", "[]"))
            if (list.length() == 0) past.text("Abhi koi command nahi", 15f, MUTED)
            for (n in list.length() - 1 downTo 0) past.tile().text(list.getString(n))
            past.addView(Button(this).apply { text = "History saaf karo"; setOnClickListener { prefs.edit().remove("history").apply(); showPast() } })
        }
        box.text("Settings", 24f)
        label("Theme")
        box.addView(Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("🌸 Cherry Blossom", "🕳 Black Hole", "🌌 Purple Space"))
            setSelection(prefs.getInt("theme", 0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: android.view.View?, i: Int, id: Long) { if (i != prefs.getInt("theme", 0)) { prefs.edit().putInt("theme", i).apply(); sky.theme = i; girlView.loadDataWithBaseURL("https://nova.local/", GIRL.replace("__T__", i.toString()), "text/html", "utf-8", null) } }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        })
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
        val names = listOf("✨ Home", "⚙ Settings", "🕘 History")
        val holder = android.widget.FrameLayout(this)
        fun open(n: Int) {
            if (n == 0) showHome() else if (n == 2) showPast()
            holder.removeAllViews(); scroll.removeAllViews()
            if (n == 0) holder.addView(home) else { scroll.addView(if (n == 1) box else past); holder.addView(scroll); scroll.scrollTo(0, 0) }
            for (i in 0..2) (tabs.getChildAt(i) as TextView).setTextColor(if (i == n) ACCENT else MUTED)
        }
        names.forEachIndexed { n, t ->
            tabs.addView(TextView(this).apply { text = t; textSize = 15f; gravity = Gravity.CENTER; setPadding(0, px(16), 0, px(16)); setOnClickListener { open(n) } },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(holder, LinearLayout.LayoutParams(-1, 0, 1f)); addView(tabs)
        }
        setContentView(android.widget.FrameLayout(this).apply { addView(sky); addView(root) })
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

// Animated background: 0 sakura, 1 black hole, 2 purple space
class Sky(context: android.content.Context, var theme: Int) : android.view.View(context) {
    private val p = android.graphics.Paint(1)
    private val seed = List(70) { FloatArray(3) { Math.random().toFloat() } }
    private var art: android.graphics.Bitmap? = null
    private var loaded = -1
    private val area = android.graphics.RectF()

    override fun onDraw(c: android.graphics.Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val t = android.os.SystemClock.uptimeMillis() % 1000000 / 1000f
        if (loaded != theme) {
            loaded = theme
            val id = resources.getIdentifier("t$theme", "drawable", context.packageName)
            art = if (id == 0) null else android.graphics.BitmapFactory.decodeResource(resources, id)
        }
        c.drawColor(intArrayOf(0xFF2A1024.toInt(), 0xFF030308.toInt(), 0xFF170B33.toInt())[theme])
        p.style = android.graphics.Paint.Style.FILL; p.alpha = 255
        // art ko poori screen par fill karo, halka sa zoom "saans" leta hua
        var scale = 1f; var left = 0f; var top = 0f
        art?.let {
            scale = maxOf(w / it.width, h / it.height) * (1.02f + .02f * kotlin.math.sin(t * .25f))
            left = (w - it.width * scale) / 2; top = (h - it.height * scale) / 2
            area.set(left, top, left + it.width * scale, top + it.height * scale)
            p.isFilterBitmap = true; c.drawBitmap(it, null, area, p)
        }
        for ((i, s) in seed.withIndex()) {
            val (a, b, z) = s
            if (theme == 0 && i < 34) {
                val x = a * w + kotlin.math.sin(t + i) * 40; val y = (b * h + t * (50 + z * 90)) % h
                c.save(); c.rotate(t * 60 * (z - .5f) + i * 30, x, y)
                p.color = 0xCCF9A8D4.toInt(); c.drawOval(x - 10 - z * 9, y - 6, x + 10 + z * 9, y + 6, p); c.restore()
            } else if (theme != 0) {
                p.color = Color.WHITE; p.alpha = (40 + 180 * kotlin.math.abs(kotlin.math.sin(t * z + i))).toInt()
                c.drawCircle(a * w, b * h * .65f, 1f + z * 2, p)
                if (theme == 2 && i < 7) {
                    val k = (t * (.2f + z * .25f) + a) % 1; val x = w * (b + .5f) - k * w; val y = k * h * .7f
                    p.strokeWidth = 4f; p.alpha = (220 * (1 - k)).toInt(); c.drawLine(x, y, x + 90, y - 60, p)
                }
            }
        }
        // black hole ke chaaron taraf ghoomti roshni (art ke hole par)
        if (theme == 1) art?.let {
            val x = left + it.width * scale * .23f; val y = top + it.height * scale * .18f
            val r = it.width * scale * .14f
            c.save(); c.rotate(14f, x, y)
            for ((i, s) in seed.withIndex()) {
                val (a, b, z) = s
                val angle = a * 6.283f + t * (1.4f - b * .9f)
                val d = r * (1.1f + b * 1.7f)
                val dx = kotlin.math.cos(angle) * d; val dy = kotlin.math.sin(angle) * d * .3f
                if (dy < 0 && kotlin.math.abs(dx) < r) continue
                p.color = if (i % 3 == 0) Color.WHITE else 0xFFC084FC.toInt(); p.alpha = 210
                c.drawCircle(x + dx, y + dy, 2f + z * 3, p)
            }
            c.restore()
        }
        // chat padhne layak rahe
        c.drawColor(0x33000000)
        postInvalidateDelayed(33)
    }
}
