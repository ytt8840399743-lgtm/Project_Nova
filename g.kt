package com.nova.ai

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("nova", MODE_PRIVATE) }
    private val providers = listOf("OpenRouter", "Gemini", "Grok")
    private val bases = listOf("https://openrouter.ai/api/v1", "https://generativelanguage.googleapis.com/v1beta/openai", "https://api.x.ai/v1")
    private val dark get() = prefs.getBoolean("dark", false)
    private val ink get() = if (dark) 0xFFF1F5F9.toInt() else 0xFF111827.toInt()
    private val surface get() = if (dark) 0xFF182033.toInt() else Color.WHITE
    private val paper get() = if (dark) 0xFF0B0F17.toInt() else 0xFFFAFAFA.toInt()
    private val blue = 0xFF2563EB.toInt()

    private var chat = JSONArray()
    private var attached: File? = null
    private var attachedText = ""
    private var taskMode = false
    private var job = 0
    private var busy = false
    private var voice: Voice? = null
    private lateinit var msgs: LinearLayout
    private lateinit var hello: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendKey: TextView
    private lateinit var holder: FrameLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(24).toFloat(); setStroke(dp(1), 0x22808890) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8)) }
    private fun label(t: String, size: Float = 14f, run: (() -> Unit)? = null) = TextView(this).apply {
        text = t; textSize = size; setTextColor(ink); setPadding(dp(10), dp(8), dp(10), dp(8))
        if (run != null) setOnClickListener { run() }
    }
    private fun pill(t: String, run: () -> Unit) = label(t, 14f, run).apply { background = shape(surface); gravity = Gravity.CENTER }
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    private fun menu(title: String, items: List<String>, run: (Int) -> Unit) {
        if (items.isEmpty()) toast("Nothing here yet")
        else AlertDialog.Builder(this).setTitle(title).setItems(items.toTypedArray()) { _, i -> run(i) }.show()
    }
    private fun array(k: String) = JSONArray(prefs.getString(k, "[]"))
    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }

    override fun onStop() { voice?.stop(); super.onStop() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = paper; window.navigationBarColor = paper
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        chat = array("chat")
        holder = FrameLayout(this)
        val tabs = LinearLayout(this)
        val home = home()
        fun open(n: Int) {
            holder.removeAllViews()
            holder.addView(if (n == 0) home else if (n == 1) media() else apps())
            for (i in 0..2) (tabs.getChildAt(i) as TextView).setTextColor(if (i == n) blue else Color.GRAY)
        }
        listOf("⌂ Home", "▧ Media", "⠿ Apps").forEachIndexed { n, t ->
            tabs.addView(label(t) { open(n) }.apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(paper, paper, if (dark) 0xFF10203A.toInt() else 0xFFDCEBFF.toInt()))
            addView(holder, LinearLayout.LayoutParams(-1, 0, 1f)); addView(tabs)
        })
        open(0); render()
    }

    private fun home(): View {
        val page = column()
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(pill("☰") { drawer() })
        top.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(pill("Mere AI ▾") {
            val slots = Keys.all(prefs)
            menu("Choose model", slots.map { providers[it.provider] + " · " + it.model }) { prefs.edit().putInt("active", slots[it].n).apply() }
        })
        top.addView(label("✎", 20f) { newChat() })
        top.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(pill("✦ Pro") { AlertDialog.Builder(this).setMessage("Pro is coming soon. Everything here works with your own API keys.").setPositiveButton("OK", null).show() })
        top.addView(pill("YT") { settings() })
        page.addView(top)
        msgs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hello = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(60), 0, 0) }
        hello.addView(label("✦", 34f).apply { setTextColor(blue); gravity = Gravity.CENTER })
        hello.addView(label("Hi, YT 👋", 28f).apply { gravity = Gravity.CENTER })
        hello.addView(label("What can I do for you?", 20f).apply { alpha = .65f; gravity = Gravity.CENTER })
        for ((t, prompt) in listOf("📝 Summarize" to "Summarize this: ", "🌐 Translate" to "Translate to Hindi: ", "📅 Daily plan" to "Make me a simple plan for today"))
            hello.addView(pill(t) { input.setText(prompt); input.setSelection(input.length()) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        scroll = ScrollView(this).apply { addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(hello); addView(msgs) }) }
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val modes = LinearLayout(this).apply { gravity = Gravity.CENTER }
        val chips = listOf("Chat", "Task").mapIndexed { i, t -> pill(t) {}.also { modes.addView(it, LinearLayout.LayoutParams(dp(80), -2).apply { setMargins(dp(4), dp(4), dp(4), dp(6)) }) } }
        fun mode(task: Boolean) { taskMode = task; chips.forEachIndexed { i, c -> val on = (i == 1) == task; c.background = shape(if (on) blue else surface); c.setTextColor(if (on) Color.WHITE else ink) } }
        chips.forEachIndexed { i, c -> c.setOnClickListener { mode(i == 1) } }
        mode(false); page.addView(modes)
        input = EditText(this).apply { hint = "Ask Mere AI..."; setTextColor(ink); setHintTextColor(Color.GRAY); maxLines = 5; background = null }
        val mic = MicBar(this, ink).apply { visibility = View.GONE }
        val key = label("🎤", 20f)
        fun done() { val heard = voice?.stop().orEmpty(); voice = null; if (heard.isNotEmpty()) input.setText(heard); mic.visibility = View.GONE; input.visibility = View.VISIBLE; key.text = "🎤" }
        key.setOnClickListener {
            if (voice != null) done()
            else {
                mic.visibility = View.VISIBLE; input.visibility = View.GONE; key.text = "■"
                val v = Voice(this, mic) { toast(it); done() }
                voice = v; v.start(input.text.toString())
            }
        }
        sendKey = label("↑", 22f) {
            if (busy) { job++; busy = false; sendKey.text = "↑"; render() } else { if (voice != null) done(); send() }
        }.apply { setTextColor(Color.WHITE); background = shape(blue); gravity = Gravity.CENTER }
        page.addView(LinearLayout(this).apply {
            background = shape(surface); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(4), dp(6), dp(4)); elevation = dp(3).toFloat()
            addView(label("+", 24f) { attach() })
            addView(input, LinearLayout.LayoutParams(0, -2, 1f)); addView(mic, LinearLayout.LayoutParams(0, -2, 1f))
            addView(key); addView(sendKey, LinearLayout.LayoutParams(dp(44), dp(44)))
        })
        return page
    }

    private fun save() = prefs.edit().putString("chat", chat.toString()).apply()
    private fun newChat() {
        if (chat.length() > 0) prefs.edit().putString("chats", array("chats").put(chat.toString()).toString()).apply()
        job++; busy = false; sendKey.text = "↑"; chat = JSONArray(); save(); render()
    }
    private fun drawer() = menu("Menu", listOf("New chat", "Chat history", "Saved prompts", "Save typed text as prompt")) { n ->
        when (n) {
            0 -> newChat()
            1 -> { val old = strings(array("chats")).asReversed()
                menu("History", old.map { JSONArray(it).getJSONObject(0).getString("content").take(50) }) { newChat(); chat = JSONArray(old[it]); save(); render() } }
            2 -> { val saved = strings(array("prompts")); menu("Saved prompts", saved) { input.setText(saved[it]) } }
            else -> if (input.text.isBlank()) toast("Type something first") else { prefs.edit().putString("prompts", array("prompts").put(input.text.toString()).toString()).apply(); toast("Saved") }
        }
    }

    private fun bubble(t: String, mine: Boolean): TextView {
        val v = label(t, 16f).apply { setTextIsSelectable(true); if (mine) background = shape(if (dark) 0xFF1E3A8A.toInt() else 0xFFE3EDFF.toInt()) }
        msgs.addView(v, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8); gravity = if (mine) Gravity.END else Gravity.START })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return v
    }
    private fun picture(bmp: Bitmap) = ImageView(this).apply { setImageBitmap(bmp); adjustViewBounds = true; maxHeight = dp(220); maxWidth = dp(260) }
    private fun copy(t: String) {
        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Nova", t)); toast("Copied")
    }
    private fun trim(from: Int) { while (chat.length() > from) chat.remove(chat.length() - 1); save() }

    private fun render() {
        msgs.removeAllViews()
        hello.visibility = if (chat.length() == 0) View.VISIBLE else View.GONE
        for (i in 0 until chat.length()) {
            val m = chat.getJSONObject(i); val t = m.getString("content"); val mine = m.getString("role") == "user"
            if (m.has("img")) BitmapFactory.decodeFile(m.getString("img"))?.let { msgs.addView(picture(it)) }
            bubble(t, mine)
            val row = LinearLayout(this)
            fun act(n: String, run: () -> Unit) = row.addView(label(n, 12f) { if (!busy) run() }.apply { setTextColor(blue) })
            if (mine) act("✎ Edit") { input.setText(t); trim(i); render() }
            else { act("↻ Regenerate") { trim(i); render(); answer() }; act("🔊 Read") { NovaService.instance?.speak(t) ?: toast("Turn Nova service on") } }
            act("⧉ Copy") { copy(t) }
            msgs.addView(row)
        }
    }

    private fun send() {
        val q = input.text.toString().trim()
        if (q.isEmpty() && attached == null && attachedText.isEmpty()) return toast("Type or attach something")
        if (taskMode) {
            val service = NovaService.instance ?: return startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            input.setText(""); service.task(q); return
        }
        val m = JSONObject().put("role", "user").put("content", (q + attachedText).ifEmpty { "Describe this image" })
        attached?.let { m.put("img", it.path) }
        attached = null; attachedText = ""; input.setText(""); input.hint = "Ask Mere AI..."
        chat.put(m); save(); render(); answer()
    }

    private fun answer() {
        busy = true; sendKey.text = "■"
        val mine = ++job
        val wait = bubble("Thinking…", false)
        val history = chat.toString()
        Thread {
            try {
                val all = JSONArray().put(JSONObject().put("role", "system").put("content",
                    "You are Mere AI, a warm assistant. Reply in the user's language and script and end with one short follow-up offer. If a picture would help, add a last line: IMG: <English topic>"))
                val past = JSONArray(history)
                for (i in maxOf(0, past.length() - 12) until past.length()) {
                    val m = past.getJSONObject(i)
                    val file = File(m.optString("img"))
                    val content: Any = if (i == past.length() - 1 && file.isFile) JSONArray()
                        .put(JSONObject().put("type", "text").put("text", m.getString("content")))
                        .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64," + Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))))
                    else m.getString("content")
                    all.put(JSONObject().put("role", m.getString("role")).put("content", content))
                }
                val reply = Keys.use(prefs) { slot ->
                    JSONObject(call(bases[slot.provider] + "/chat/completions", JSONObject().put("model", slot.model).put("messages", all).toString(), slot.key))
                        .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                }
                val topic = Regex("IMG:\\s*(.+)").find(reply)?.groupValues?.get(1)
                val bmp = try {
                    topic?.let {
                        val pages = JSONObject(fetch("https://en.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=1&prop=pageimages&pithumbsize=600&gsrsearch=" + Uri.encode(it)).bufferedReader().readText())
                            .getJSONObject("query").getJSONObject("pages")
                        BitmapFactory.decodeStream(fetch(pages.getJSONObject(pages.keys().next()).getJSONObject("thumbnail").getString("source")))
                    }
                } catch (e: Exception) { null }
                runOnUiThread { if (mine == job) {
                    busy = false; sendKey.text = "↑"
                    chat.put(JSONObject().put("role", "assistant").put("content", reply.replace(Regex("IMG:.*"), "").trim())); save(); render()
                    bmp?.let { msgs.addView(picture(it)) }
                } }
            } catch (e: Exception) { runOnUiThread { if (mine == job) { busy = false; sendKey.text = "↑"; wait.text = "Error: ${e.message}\nTap to retry"; wait.setOnClickListener { render(); answer() } } } }
        }.start()
    }

    private fun attach() = menu("Attach", listOf("Image or text file", "Camera")) { n ->
        try {
            if (n == 0) startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "text/*")), 1)
            else startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), 2)
        } catch (e: Exception) { toast("No app found for this") }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (result != RESULT_OK || data == null) return
        try {
            val uri = data.data
            if (code == 1 && uri != null && contentResolver.getType(uri)?.startsWith("text") == true) {
                attachedText = "\n\nFile:\n" + contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText().take(8000) }
            } else {
                @Suppress("DEPRECATION")
                val bmp = if (code == 2) data.extras?.get("data") as Bitmap
                    else BitmapFactory.decodeStream(contentResolver.openInputStream(uri!!), null, BitmapFactory.Options().apply { inSampleSize = 2 })!!
                val file = File(File(filesDir, "media").apply { mkdirs() }, "${System.currentTimeMillis()}.jpg")
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 75, it) }
                attached = file
            }
            input.hint = "Attached. Ask about it…"; toast("Attached")
        } catch (e: Exception) { toast("Could not attach this file") }
    }

    private fun media(): View {
        val page = column()
        page.addView(label("Media", 24f))
        val files = File(filesDir, "media").listFiles().orEmpty().sortedDescending()
        if (files.isEmpty()) page.addView(label("No images yet. Attach one with +"))
        for (f in files) BitmapFactory.decodeFile(f.path)?.let { bmp ->
            page.addView(picture(bmp).apply { setOnClickListener { menu("Image", listOf("Delete")) { f.delete(); holder.removeAllViews(); holder.addView(media()) } } })
        }
        return ScrollView(this).apply { addView(page) }
    }

    private fun apps(): View {
        val page = column()
        page.addView(label("Apps", 24f))
        fun item(t: String, run: () -> Unit) = page.addView(pill(t, run), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        item("🎙 Live talk") { NovaService.instance?.startLive() ?: startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        item("🕘 Command history") { menu("Commands", strings(array("history")).asReversed()) { } }
        item("⚙ Settings") { settings() }
        return ScrollView(this).apply { addView(page) }
    }

    private fun settings() {
        val page = column()
        page.addView(label("Settings", 24f))
        page.addView(Switch(this).apply { text = "Dark mode"; setTextColor(ink); isChecked = dark; setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("dark", on).apply(); recreate() } })
        fun field(t: String, value: String) = EditText(this).apply { hint = t; setText(value); setSingleLine(); setTextColor(ink); setHintTextColor(Color.GRAY); page.addView(this) }
        fun item(t: String, run: () -> Unit) = page.addView(pill(t, run), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        for (x in listOf("", "1", "2")) {
            page.addView(label(if (x.isEmpty()) "Main API key" else "Backup key $x"))
            val names = providers.map { it }
            var who = prefs.getInt("provider$x", 0)
            val pick = label("Provider: ${names[who]} ▾")
            pick.setOnClickListener { menu("Provider", names) { who = it; pick.text = "Provider: ${names[it]} ▾" } }
            page.addView(pick)
            val key = field("API key", prefs.getString("key$x", "").orEmpty()).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
            val model = field("Model", prefs.getString("model$x", "").orEmpty())
            fun store() = prefs.edit().putInt("provider$x", who).putString("key$x", key.text.toString().trim()).putString("model$x", model.text.toString().trim()).apply()
            item("Save") { store(); toast("Saved") }
            item("Test key / choose model") {
                store()
                val url = bases[who] + "/models"; val secret = key.text.toString().trim()
                Thread {
                    try {
                        val data = JSONObject(call(url, null, secret)).getJSONArray("data")
                        val ids = List(data.length()) { data.getJSONObject(it).getString("id").removePrefix("models/") }
                        runOnUiThread { menu("Choose a model", ids) { model.setText(ids[it]); store() } }
                    } catch (e: Exception) { runOnUiThread { toast("Error: ${e.message}") } }
                }.start()
            }
        }
        item("Speaking language") { menu("Language", listOf("Hinglish / English", "Hindi")) { prefs.edit().putString("lang", if (it == 0) "en-IN" else "hi-IN").apply() } }
        item("Nova's voice") { val v = listOf("Kore", "Aoede", "Puck", "Charon"); menu("Voice", v) { prefs.edit().putString("voice", v[it]).apply() } }
        item("Nova on/off (Accessibility)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        item("Allow mic, calls and contacts") { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.CALL_PHONE, android.Manifest.permission.READ_CONTACTS), 1) }
        holder.removeAllViews(); holder.addView(ScrollView(this).apply { addView(page) })
    }

    private fun fetch(u: String) = URL(u).openConnection().apply { setRequestProperty("User-Agent", "NovaApp/1.0 (Android)") }.getInputStream()

    private fun call(url: String, body: String?, key: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 45000
        c.setRequestProperty("Authorization", "Bearer $key")
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
        if (c.responseCode >= 300) throw Exception("API ${c.responseCode}: " + (c.errorStream?.bufferedReader()?.readText()?.take(200) ?: ""))
        return c.inputStream.bufferedReader().readText()
    }
}
