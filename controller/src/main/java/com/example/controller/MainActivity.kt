package com.example.controller

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.TreeMap

class MainActivity : Activity() {

    companion object {
        const val REQ_ASSIGN = 1
        const val REQ_FOLDER = 2
        const val REQ_TXT = 3
        const val MATCH = -1
        const val WRAP = -2
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var info: TextView
    private lateinit var gapBox: EditText
    private lateinit var pasteBox: EditText
    private lateinit var onlyBox: EditText
    private lateinit var sendChk: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("controller", MODE_PRIVATE)
        buildUi()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        saveInputs()
    }

    private fun dp(v: Int): Int {
        return (v * resources.displayMetrics.density + 0.5f).toInt()
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    }

    private fun btn(label: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.setAllCaps(false)
        b.minHeight = dp(48)
        b.setOnClickListener { onClick() }
        return b
    }

    private fun label(s: String): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = 12f
        t.setPadding(0, dp(10), 0, 0)
        return t
    }

    private fun buildUi() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(16), dp(16), dp(16))
        val sv = ScrollView(this)
        sv.addView(box)
        setContentView(sv)

        val title = TextView(this)
        title.text = "Browser Controller"
        title.textSize = 22f
        box.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))

        info = TextView(this)
        info.textSize = 13f
        info.setPadding(0, dp(8), 0, dp(8))
        box.addView(info, LinearLayout.LayoutParams(MATCH, WRAP))

        box.addView(btn("1. Load assignments.txt") {
            saveInputs()
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            startActivityForResult(i, REQ_ASSIGN)
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        box.addView(btn("2. Choose image folder") {
            saveInputs()
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            startActivityForResult(i, REQ_FOLDER)
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        box.addView(btn("3. Choose txt file (optional)") {
            saveInputs()
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            startActivityForResult(i, REQ_TXT)
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        box.addView(btn("Remove txt file") {
            prefs.edit().remove("txt").apply()
            refresh()
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        box.addView(label("Seconds between opening one browser and the next:"), LinearLayout.LayoutParams(MATCH, WRAP))
        gapBox = EditText(this)
        gapBox.setText(prefs.getInt("gap", 10).toString())
        gapBox.inputType = InputType.TYPE_CLASS_NUMBER
        box.addView(gapBox, LinearLayout.LayoutParams(MATCH, WRAP))

        box.addView(label("Seconds between each paste inside a browser:"), LinearLayout.LayoutParams(MATCH, WRAP))
        pasteBox = EditText(this)
        pasteBox.setText(prefs.getInt("pgap", 5).toString())
        pasteBox.inputType = InputType.TYPE_CLASS_NUMBER
        box.addView(pasteBox, LinearLayout.LayoutParams(MATCH, WRAP))

        box.addView(label("Only these browsers (e.g. 1-3 or 1 5 7). Empty = every browser in assignments.txt:"), LinearLayout.LayoutParams(MATCH, WRAP))
        onlyBox = EditText(this)
        onlyBox.setText(prefs.getString("only", "") ?: "")
        onlyBox.inputType = InputType.TYPE_CLASS_TEXT
        box.addView(onlyBox, LinearLayout.LayoutParams(MATCH, WRAP))

        sendChk = CheckBox(this)
        sendChk.text = "Press Send automatically after pasting"
        sendChk.isChecked = prefs.getBoolean("autosend", true)
        box.addView(sendChk, LinearLayout.LayoutParams(MATCH, WRAP))

        box.addView(btn("START - open all browsers") { start() }, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(btn("STOP") {
            stopService(Intent(this, RunService::class.java))
            toast("Stopped")
        }, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun saveInputs() {
        val g = gapBox.text.toString().trim().toIntOrNull() ?: 10
        val p = pasteBox.text.toString().trim().toIntOrNull() ?: 5
        prefs.edit()
            .putInt("gap", if (g < 0) 0 else g)
            .putInt("pgap", if (p < 1) 1 else p)
            .putString("only", onlyBox.text.toString().trim())
            .putBoolean("autosend", sendChk.isChecked)
            .apply()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val u = data?.data ?: return
        if (requestCode == REQ_ASSIGN) {
            try {
                val bytes = contentResolver.openInputStream(u)?.use { it.readBytes() }
                val text = if (bytes == null) "" else String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
                prefs.edit()
                    .putString("assign_text", text)
                    .putString("assign_name", queryName(u) ?: "file")
                    .apply()
            } catch (e: Exception) {
                toast("Cannot read that file")
            }
        } else if (requestCode == REQ_FOLDER) {
            try {
                contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
            }
            prefs.edit().putString("folder", u.toString()).apply()
        } else if (requestCode == REQ_TXT) {
            try {
                contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
            }
            prefs.edit().putString("txt", u.toString()).apply()
        }
        refresh()
    }

    private fun queryName(u: Uri): String? {
        return try {
            contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun folderLabel(s: String): String {
        return try {
            Uri.decode(DocumentsContract.getTreeDocumentId(Uri.parse(s)))
        } catch (e: Exception) {
            "chosen"
        }
    }

    // Lines look like:  1,1 2 3 4     (browser, image numbers)
    private fun parseAssign(text: String): TreeMap<Int, String> {
        val out = TreeMap<Int, String>()
        val re = Regex("^\\s*(\\d+)\\s*[,:=\\t]\\s*(.*)$")
        for (line in text.lines()) {
            val m = re.find(line) ?: continue
            val id = m.groupValues[1].toIntOrNull() ?: continue
            val nums = m.groupValues[2].trim()
            if (nums.isNotEmpty()) out[id] = nums
        }
        return out
    }

    private fun parseNums(s: String): List<Int> {
        val out = ArrayList<Int>()
        for (tok in s.split(Regex("[\\s,;]+"))) {
            if (tok.isEmpty()) continue
            val d = tok.indexOf('-')
            if (d > 0) {
                val a = tok.substring(0, d).toIntOrNull()
                val b = tok.substring(d + 1).toIntOrNull()
                if (a != null && b != null && a <= b && b - a < 1000) {
                    for (k in a..b) {
                        if (!out.contains(k)) out.add(k)
                    }
                }
            } else {
                val k = tok.toIntOrNull()
                if (k != null && !out.contains(k)) out.add(k)
            }
        }
        return out
    }

    private fun refresh() {
        val map = parseAssign(prefs.getString("assign_text", "") ?: "")
        val f = prefs.getString("folder", null)
        val t = prefs.getString("txt", null)
        val sb = StringBuilder()
        if (map.isEmpty()) {
            sb.append("Assignments: not loaded\n")
        } else {
            sb.append("Assignments: ").append(prefs.getString("assign_name", "file")).append(" - ")
                .append(map.size).append(" browsers (")
            var n = 0
            for (id in map.keys) {
                if (n >= 8) {
                    sb.append(" ...")
                    break
                }
                if (n > 0) sb.append(", ")
                sb.append(id)
                n++
            }
            sb.append(")\n")
        }
        sb.append("Image folder: ").append(if (f == null) "NOT CHOSEN" else folderLabel(f)).append("\n")
        sb.append("Txt file: ").append(if (t == null) "none" else (queryName(Uri.parse(t)) ?: "chosen"))
        info.text = sb.toString()
    }

    private fun start() {
        saveInputs()
        val map = parseAssign(prefs.getString("assign_text", "") ?: "")
        if (map.isEmpty()) {
            toast("Load assignments.txt first")
            return
        }
        val folder = prefs.getString("folder", null)
        if (folder == null) {
            toast("Choose the image folder first")
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Turn on 'Display over other apps' for Controller, then tap START again")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 10)
        }
        val only = parseNums(onlyBox.text.toString())
        val ids = ArrayList<Int>()
        val nums = ArrayList<String>()
        for ((id, n) in map) {
            if (only.isEmpty() || only.contains(id)) {
                ids.add(id)
                nums.add(n)
            }
        }
        if (ids.isEmpty()) {
            toast("None of those browsers are in assignments.txt")
            return
        }
        val i = Intent(this, RunService::class.java)
        i.putExtra("ids", ids.toIntArray())
        i.putStringArrayListExtra("nums", nums)
        i.putExtra("gap", prefs.getInt("gap", 10))
        i.putExtra("pgap", prefs.getInt("pgap", 5))
        i.putExtra("autosend", prefs.getBoolean("autosend", true))
        i.putExtra("folder", folder)
        i.putExtra("txt", prefs.getString("txt", null))
        startForegroundService(i)
        toast("Opening " + ids.size + " browsers, starting with browser " + ids[0])
    }
}
