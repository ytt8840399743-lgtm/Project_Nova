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

class MainActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val prefs = getSharedPreferences("nova", MODE_PRIVATE)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(56, 140, 56, 56) }
        fun label(t: String, size: Float = 14f) = box.addView(TextView(this).apply { text = t; textSize = size; setPadding(0, 32, 0, 8) })
        label("Nova", 34f)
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
        box.addView(Button(this).apply {
            text = "Nova on/off (Accessibility settings)"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        setContentView(ScrollView(this).apply { addView(box) })
    }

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
