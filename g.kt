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

    override fun onDestroy() { SixEyes.open = false; super.onDestroy() }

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
        if (intent.getBooleanExtra("six", false)) openSix()
    }

    private var sixAsk: ((String) -> Unit)? = null
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); i.getStringExtra("q")?.let { sixAsk?.invoke(it) }; if (i.hasExtra("six")) { if (i.getBooleanExtra("six", false)) openSix() else closeSix() } }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (six != null) closeSix() else super.onBackPressed() }

    // ---------- Six Eyes Mode ----------
    private var six: FrameLayout? = null
    private var walk = 0

    private fun closeSix() { SixEyes.open = false; sixAsk = null; walk++; NovaService.instance?.stopSpeaking(); six?.let { (it.parent as android.view.ViewGroup).removeView(it) }; six = null }

    private fun openSix() {
        if (six != null) return
        val root = FrameLayout(this).apply { setBackgroundColor(0xF2050914.toInt()); isClickable = true; fitsSystemWindows = true }
        val fx = SixEyes(this)
        val page = column().apply { alpha = 0f }
        fun chip(t: String, run: (TextView) -> Unit) = TextView(this).apply {
            text = t; textSize = 12f; setTextColor(0xFFBAE6FD.toInt()); gravity = Gravity.CENTER; setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply { setColor(0x3338BDF8); setStroke(dp(1), 0xFF22D3EE.toInt()); cornerRadius = dp(14).toFloat() }
            setOnClickListener { run(this) }
        }
        fun row(vararg v: View) = LinearLayout(this).apply { for (x in v) addView(x, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
        val board = FrameLayout(this)
        val info = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f; setTextIsSelectable(true) }
        var target: Inspector? = null
        var says = listOf<String>()
        var paused = false
        fun play() {
            val mine = ++walk
            Thread {
                for ((i, line) in says.withIndex()) {
                    if (mine != walk) return@Thread
                    runOnUiThread { target?.pick(i); NovaService.instance?.speak(line) }
                    Thread.sleep(800)
                    var waited = 0
                    while (mine == walk && NovaService.instance?.isSpeaking() == true && waited < 300) { Thread.sleep(100); waited++ }
                    Thread.sleep(700)
                }
            }.start()
        }
        var photo: File? = null
        val ask = EditText(this).apply { hint = "Ask: RTX 5080"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); setSingleLine() }
        fun look() {
            val q = ask.text.toString().trim().ifEmpty { if (photo != null) "What is in this photo?" else "" }
            if (q.isEmpty()) return toast("Type a question first")
            val mine = ++walk; info.text = "Scanning…"; board.removeAllViews()
            val lang = prefs.getString("reply", "Hinglish")
            Thread {
                try {
                    val bmp = photo?.let { BitmapFactory.decodeFile(it.path) } ?: try {
                        val pages = JSONObject(fetch("https://en.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=1&prop=pageimages&pithumbsize=800&gsrsearch=" + Uri.encode(q)).bufferedReader().readText()).getJSONObject("query").getJSONObject("pages")
                        BitmapFactory.decodeStream(fetch(pages.getJSONObject(pages.keys().next()).getJSONObject("thumbnail").getString("source")))
                    } catch (e: Exception) { null }
                    val content = JSONArray().put(JSONObject().put("type", "text").put("text",
                        "Question: $q. Reply ONLY JSON: {\"title\":\"\",\"summary\":\"2 sentences\",\"specs\":[\"Release/Tier: ..\"],\"callouts\":[{\"label\":\"\",\"x\":50,\"y\":50,\"say\":\"one sentence\"}]}. Max 6 specs, 4 callouts; x,y are percent positions of that part in the attached image. Write in $lang. If unsure of a fact, say unknown."))
                    bmp?.let {
                        val bytes = java.io.ByteArrayOutputStream(); it.compress(Bitmap.CompressFormat.JPEG, 75, bytes)
                        content.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))))
                    }
                    val reply = Keys.use(prefs) { slot ->
                        val body = JSONObject().put("model", slot.model).put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content))).toString()
                        val text = JSONObject(call(bases[slot.provider] + "/chat/completions", body, slot.key)).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                        JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1))
                    }
                    val marks = reply.optJSONArray("callouts") ?: JSONArray()
                    val list = List(marks.length()) { marks.getJSONObject(it) }
                    val specs = reply.optJSONArray("specs") ?: JSONArray()
                    runOnUiThread { if (mine == walk && six != null) {
                        says = list.map { it.optString("say") }
                        info.text = reply.optString("title") + "\n" + reply.optString("summary") + "\n\n" + strings(specs).joinToString("\n") { "◆ $it" } +
                            "\n\nAI knowledge, not live data. Crosshair positions are approximate."
                        if (bmp != null) { target = Inspector(this, bmp, list) { i -> walk++; NovaService.instance?.speak(says[i]) }; board.addView(target) }
                        play()
                    } }
                } catch (e: Exception) { runOnUiThread { if (mine == walk) info.text = "Error: ${e.message}" } }
            }.start()
        }
        sixAsk = { q -> ask.setText(q); photo = attached; attached = null; look() }
        SixEyes.open = true
        val vision = chip("📷 Vision") { attach() }
        val pin = chip("📌 Pin") { if (info.text.isBlank()) toast("Nothing to pin") else { prefs.edit().putString("pins", array("pins").put(info.text.toString()).toString()).apply(); toast("Pinned") } }
        val pins = chip("🗂 Pins") { val p = strings(array("pins")).asReversed(); menu("Pinned", p.map { it.take(40) }) { info.text = p[it] } }
        val voiceChip = chip("🗣 " + prefs.getString("reply", "Hinglish")) { c -> val all = listOf("Hinglish", "Hindi", "English"); menu("Reply language", all) { prefs.edit().putString("reply", all[it]).apply(); c.text = "🗣 " + all[it] } }
        val levels = listOf("Minimal", "Tactical", "Full")
        val extra = row(pin, pins)
        fun density(n: Int) { fx.density = n; extra.visibility = if (n == 0) View.GONE else View.VISIBLE; prefs.edit().putInt("density", n).apply() }
        val hud = chip("◎ HUD " + levels[prefs.getInt("density", 1)]) { c -> val n = (prefs.getInt("density", 1) + 1) % 3; density(n); c.text = "◎ HUD " + levels[n] }
        page.addView(Space(this), LinearLayout.LayoutParams(1, dp(86)))
        page.addView(row(vision, voiceChip, hud, chip("✕ Close") { closeSix() }))
        page.addView(ScrollView(this).apply { addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(board); addView(info) }) }, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(row(chip("⏸ Pause") { c -> paused = !paused; if (paused) { walk++; NovaService.instance?.stopSpeaking(); c.text = "▶ Replay" } else { c.text = "⏸ Pause"; play() } }))
        page.addView(extra)
        page.addView(row(ask, chip("Scan ➤") { val c = SixEyes.command(ask.text.toString()); if (c == false) closeSix() else { photo = attached; attached = null; look() } }))
        density(prefs.getInt("density", 1))
        root.addView(fx); root.addView(page)
        six = root
        addContentView(root, android.view.ViewGroup.LayoutParams(-1, -1))
        page.animate().alpha(1f).setStartDelay(1100).setDuration(400).start()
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
        fun done(then: () -> Unit = {}) {
            val v = voice ?: return then(); voice = null; key.text = "…"
            v.stop { heard -> if (heard.isNotEmpty()) input.setText(heard); mic.visibility = View.GONE; input.visibility = View.VISIBLE; key.text = "🎤"; then() }
        }
        key.setOnClickListener {
            if (voice != null) done()
            else {
                mic.visibility = View.VISIBLE; input.visibility = View.GONE; key.text = "■"
                val v = Voice(this, mic) { toast(it); mic.visibility = View.GONE; input.visibility = View.VISIBLE; key.text = "🎤"; voice = null }
                voice = v; v.start(input.text.toString())
            }
        }
        sendKey = label("↑", 22f) {
            if (busy) { job++; busy = false; sendKey.text = "↑"; render() } else done { send() }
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
            else { act("↻ Regenerate") { trim(i); render(); answer() }; act("🔊 Read / Stop") { NovaService.instance?.let { if (it.isSpeaking()) it.stopSpeaking() else it.speak(t) } ?: toast("Turn Nova service on") } }
            act("⧉ Copy") { copy(t) }
            msgs.addView(row)
        }
    }

    private fun send() {
        val q = input.text.toString().trim()
        SixEyes.command(q)?.let { input.setText(""); if (it) openSix() else closeSix(); return }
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
        item("👁 Six Eyes Mode") { openSix() }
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
        item("▶ Test voice") { NovaService.instance?.speak("Hello, I am Nova. How can I help you?") ?: toast("Turn Nova service on") }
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

// Apna original design: pattiyan khulti hain, shockwave, phir chhe aankhon wala emblem
class SixEyes(context: android.content.Context) : View(context) {
    companion object {
        @Volatile var open = false
        fun command(t: String): Boolean? {
            val q = t.lowercase().trim().trimEnd('.', '।', '!')
            if (open && q in listOf("बंद करो", "band karo", "close", "close it", "बंद कर दो")) return false
            if (!Regex("six(th)?[ -]?eyes?|सिक्स(्थ| )? ?आई").containsMatchIn(q)) return null
            return !Regex("close|exit|band|बंद|क्लोज").containsMatchIn(q)
        }
    }
    var density = 1
    private val born = android.os.SystemClock.uptimeMillis()
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    // kam battery ya power saver par halka animation
    private val lite = (context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isPowerSaveMode ||
        (context.getSystemService(android.content.Context.BATTERY_SERVICE) as android.os.BatteryManager).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) < 20

    override fun onDraw(c: android.graphics.Canvas) {
        val t = (android.os.SystemClock.uptimeMillis() - born) / 1000f
        val u = (t / 1.5f).coerceAtMost(1f)
        val move = u * u * (3 - 2 * u)
        val w = width.toFloat(); val x = w / 2
        val y = height * .4f + (64 * resources.displayMetrics.density - height * .4f) * move
        val r = w * .3f + (w * .09f - w * .3f) * move
        p.style = android.graphics.Paint.Style.STROKE
        for (i in 0..2) {
            p.color = 0xFF22D3EE.toInt(); p.alpha = 220 - i * 60; p.strokeWidth = 5f - i
            val q = r * (1 + i * .22f)
            for (k in 0..2) c.drawArc(x - q, y - q, x + q, y + q, t * (40 + i * 30) * (if (i == 1) -1 else 1) + k * 120, 70f, false, p)
        }
        p.style = android.graphics.Paint.Style.FILL
        for (i in 0..5) {
            val a = i * 1.047f + t * .6f
            val ex = x + kotlin.math.cos(a) * r * .55f; val ey = y + kotlin.math.sin(a) * r * .55f
            p.color = 0xFF0EA5E9.toInt(); c.drawCircle(ex, ey, r * .17f, p)
            p.color = 0xFFE0F2FE.toInt(); c.drawCircle(ex, ey, r * (.06f + .015f * kotlin.math.sin(t * 3 + i)), p)
        }
        p.color = 0xFF67E8F9.toInt(); c.drawCircle(x, y, r * .2f, p)
        if (u < 1f) {
            val cy = height * .4f
            p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 14f; p.color = 0xFF22D3EE.toInt(); p.alpha = (255 * (1 - u)).toInt()
            c.drawCircle(x, cy, w * u * 1.2f, p)
            p.style = android.graphics.Paint.Style.FILL
            for (i in 0..8) {
                val side = if (i % 2 == 0) -1 else 1
                c.save(); c.rotate(-12f + i * 3 + side * u * 25, x, cy)
                val top = cy - w * .36f + i * w * .08f
                p.color = 0xFFE5E7EB.toInt(); p.alpha = (255 * (1 - u * u)).toInt()
                val slide = side * move * w * 1.3f
                c.drawRoundRect(x - w * .45f + slide, top, x + w * .45f + slide, top + w * .065f, 12f, 12f, p)
                c.restore()
            }
            if (!lite) for (i in 0..50) { val a = i * 2.4f; val d = u * w * (.2f + (i % 7) * .1f); p.color = 0xFF67E8F9.toInt(); p.alpha = (255 * (1 - u)).toInt(); c.drawCircle(x + kotlin.math.cos(a) * d, cy + kotlin.math.sin(a) * d, 4f, p) }
        }
        if (u < 1f) postInvalidateOnAnimation() else postInvalidateDelayed(if (lite || density == 0) 100L else 33L)
    }
}

// Image par crosshair jo callout tak glide karta hai; tap se inspect
class Inspector(context: android.content.Context, private val bmp: Bitmap, private val marks: List<JSONObject>, private val tapped: (Int) -> Unit) : View(context) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var at = 0
    private var cx = 0f
    private var cy = 0f
    fun pick(i: Int) { at = i; invalidate() }
    private fun px(i: Int) = marks[i].optDouble("x", 50.0).toFloat().coerceIn(5f, 95f) / 100 * width
    private fun py(i: Int) = marks[i].optDouble("y", 50.0).toFloat().coerceIn(8f, 92f) / 100 * height
    override fun onMeasure(w: Int, h: Int) { val wide = MeasureSpec.getSize(w); setMeasuredDimension(wide, wide * bmp.height / bmp.width) }
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.action == android.view.MotionEvent.ACTION_UP && marks.isNotEmpty()) {
            val i = marks.indices.minByOrNull { kotlin.math.hypot(px(it) - e.x, py(it) - e.y) }!!
            pick(i); tapped(i)
        }
        return true
    }
    override fun onDraw(c: android.graphics.Canvas) {
        c.drawBitmap(bmp, null, android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), p)
        if (at >= marks.size) return
        cx += (px(at) - cx) * .18f; cy += (py(at) - cy) * .18f
        val d = resources.displayMetrics.density
        p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0xFF22D3EE.toInt()
        c.drawCircle(cx, cy, 18 * d, p)
        c.drawLine(cx - 28 * d, cy, cx - 8 * d, cy, p); c.drawLine(cx + 8 * d, cy, cx + 28 * d, cy, p)
        c.drawLine(cx, cy - 28 * d, cx, cy - 8 * d, p); c.drawLine(cx, cy + 8 * d, cx, cy + 28 * d, p)
        val label = marks[at].optString("label")
        p.textSize = 13 * d
        val tw = p.measureText(label) + 16 * d
        val bx = if (cx < width / 2) (width - tw - 4 * d) else 4 * d
        val by = if (cy < height / 2) height - 32 * d else 6 * d
        c.drawLine(cx, cy, bx + tw / 2, by + 13 * d, p)
        p.style = android.graphics.Paint.Style.FILL; p.color = 0xEE082F49.toInt(); c.drawRoundRect(bx, by, bx + tw, by + 26 * d, 8 * d, 8 * d, p)
        p.color = Color.WHITE; c.drawText(label, bx + 8 * d, by + 18 * d, p)
        postInvalidateDelayed(16)
    }
}
