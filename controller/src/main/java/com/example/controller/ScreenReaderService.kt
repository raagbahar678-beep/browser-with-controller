package com.example.controller

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Shows a floating SAVE button on top of the browser apps. One tap reads the text that the
// browser page exposes to Android and saves the last reply to a txt file in the folder you chose.
class ScreenReaderService : AccessibilityService() {

    companion object {
        const val BROWSER_PREFIX = "com.example.myapp."
    }

    private class Line(
        val text: String,
        val label: Boolean,
        val top: Int,
        val bottom: Int,
        val cls: String,
        val clickable: Boolean
    )

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private var wm: WindowManager? = null
    private var button: TextView? = null
    @Volatile private var busy = false
    private val uiWords = setOf("copy", "copied", "retry", "edit", "share", "download", "regenerate")

    private fun dp(v: Int): Int {
        return (v * resources.displayMetrics.density + 0.5f).toInt()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = getSharedPreferences("controller", MODE_PRIVATE)
        addButton()
        updateVisibility()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val t = event.eventType
        if (t == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || t == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            updateVisibility()
        }
    }

    override fun onInterrupt() {
    }

    override fun onDestroy() {
        try {
            val b = button
            if (b != null) wm?.removeView(b)
        } catch (e: Exception) {
        }
        button = null
        super.onDestroy()
    }

    private fun toast(s: String) {
        handler.post { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }
    }

    private fun addButton() {
        val w = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = w
        val b = TextView(this)
        b.text = "SAVE"
        b.setTextColor(Color.WHITE)
        b.setBackgroundColor(0xDD1565C0.toInt())
        b.textSize = 14f
        b.gravity = Gravity.CENTER
        b.setPadding(dp(14), dp(10), dp(14), dp(10))
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dp(8)
        lp.y = dp(220)
        var sx = 0
        var sy = 0
        var dx = 0f
        var dy = 0f
        var moved = false
        b.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = lp.x
                    sy = lp.y
                    dx = e.rawX
                    dy = e.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val mx = (e.rawX - dx).toInt()
                    val my = (e.rawY - dy).toInt()
                    if (Math.abs(mx) > dp(6) || Math.abs(my) > dp(6)) moved = true
                    if (moved) {
                        lp.x = sx + mx
                        lp.y = sy + my
                        try {
                            w.updateViewLayout(b, lp)
                        } catch (ex: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) capture()
                    true
                }
                else -> false
            }
        }
        b.visibility = View.GONE
        w.addView(b, lp)
        button = b
    }

    // The button is only shown while one of the numbered browser apps is on screen.
    private fun updateVisibility() {
        val pkg = try {
            rootInActiveWindow?.packageName?.toString()
        } catch (e: Exception) {
            null
        }
        if (pkg == null) return
        val b = button ?: return
        val want = if (pkg.startsWith(BROWSER_PREFIX)) View.VISIBLE else View.GONE
        if (b.visibility != want) b.visibility = want
    }

    private fun capture() {
        if (busy) return
        val root = rootInActiveWindow
        if (root == null) {
            toast("Cannot read the screen, try again")
            return
        }
        busy = true
        button?.text = "..."
        val mode = prefs.getInt("exp_mode", 0)
        Thread {
            val msg: String = try {
                val lines = collect(root)
                val res = buildText(lines, mode)
                if (res.first.isBlank()) {
                    "Nothing readable found on this screen (lines seen: " + lines.size + ")"
                } else {
                    val name = saveText(res.first, res.second)
                    "Saved " + res.first.length + " characters to " + name +
                        (if (res.second.isNotEmpty()) " (" + res.second + ")" else "")
                }
            } catch (e: Throwable) {
                "Save failed: " + (e.message ?: e.toString())
            }
            handler.post {
                busy = false
                button?.text = "SAVE"
            }
            toast(msg)
        }.start()
    }

    // Walks the page's accessibility tree (in reading order) and collects every piece of text.
    private fun collect(root: AccessibilityNodeInfo): ArrayList<Line> {
        val out = ArrayList<Line>()
        val stack = ArrayList<AccessibilityNodeInfo>()
        stack.add(root)
        var count = 0
        val r = Rect()
        while (stack.isNotEmpty() && count < 30000) {
            val n = stack.removeAt(stack.size - 1)
            count++
            if (n.isEditable) continue
            val t = n.text?.toString() ?: ""
            val d = n.contentDescription?.toString() ?: ""
            val cc = n.childCount
            if (t.isNotBlank() || (d.isNotBlank() && (n.isClickable || cc == 0))) {
                n.getBoundsInScreen(r)
                val isLabel = t.isBlank()
                out.add(
                    Line(
                        if (isLabel) d else t, isLabel, r.top, r.bottom,
                        n.className?.toString() ?: "", n.isClickable
                    )
                )
            }
            for (k in cc - 1 downTo 0) {
                val c = n.getChild(k)
                if (c != null) stack.add(c)
            }
        }
        return out
    }

    private fun isMarker(l: Line): Boolean {
        val s = l.text.trim().lowercase()
        return s == "retry" || s.contains("positive feedback") || s.contains("negative feedback") ||
            s.contains("good response") || s.contains("bad response")
    }

    // mode 0 = last reply (found between the reply button rows), 1 = whole page, 2 = debug dump
    private fun buildText(lines: List<Line>, mode: Int): Pair<String, String> {
        if (mode == 2) return Pair(debugDump(lines), "debug dump")
        if (mode == 1) return Pair(assemble(lines, 0, lines.size - 1), "whole page")
        val groups = ArrayList<IntArray>()
        var gs = -1
        var ge = -1
        for (i in lines.indices) {
            val l = lines[i]
            if (isMarker(l)) {
                if (gs < 0) gs = i
                ge = i
            } else if (!l.label && gs >= 0) {
                groups.add(intArrayOf(gs, ge))
                gs = -1
            }
        }
        if (gs >= 0) groups.add(intArrayOf(gs, ge))
        if (groups.isEmpty()) {
            return Pair(assemble(lines, 0, lines.size - 1), "reply buttons not found, saved whole page")
        }
        val last = groups[groups.size - 1]
        val from = if (groups.size >= 2) groups[groups.size - 2][1] + 1 else 0
        val to = last[0] - 1
        return Pair(assemble(lines, from, to), "last reply")
    }

    // Joins the pieces: pieces on the same row are glued together, new blocks go on new lines.
    private fun assemble(lines: List<Line>, from: Int, to: Int): String {
        val gap = dp(10)
        val sb = StringBuilder()
        var prev: Line? = null
        var lastText = ""
        var i = if (from < 0) 0 else from
        val end = if (to >= lines.size) lines.size - 1 else to
        while (i <= end) {
            val l = lines[i]
            i++
            if (l.label) continue
            val tl = l.text.trim().lowercase()
            if (tl.isEmpty() || uiWords.contains(tl)) continue
            if (l.text == lastText) continue
            val p = prev
            if (p != null) {
                if (l.top < p.bottom - 1 && l.top >= p.top - 1) {
                    val a = sb.lastOrNull()
                    val b = l.text.firstOrNull()
                    val needSpace = a != null && b != null && !a.isWhitespace() && !b.isWhitespace() &&
                        ".,;:!?)]}".indexOf(b) < 0 && a != '('
                    if (needSpace) sb.append(' ')
                } else if (l.top - p.bottom > gap) {
                    sb.append("\n\n")
                } else {
                    sb.append("\n")
                }
            }
            sb.append(l.text)
            prev = l
            lastText = l.text
        }
        return sb.toString().trim()
    }

    private fun debugDump(lines: List<Line>): String {
        val sb = StringBuilder()
        for (k in lines.indices) {
            val l = lines[k]
            val t = if (l.text.length > 160) l.text.substring(0, 160) + "..." else l.text
            sb.append(k).append(if (l.label) " L " else " T ").append(l.top).append('-').append(l.bottom)
            sb.append(if (l.clickable) " click " else " ").append(l.cls).append(" | ")
            sb.append(t.replace('\n', ' ')).append('\n')
        }
        return sb.toString()
    }

    private fun findChild(tree: Uri, parentId: String, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name) {
                    return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
                }
            }
        }
        return null
    }

    // Saves into the folder chosen in Controller (button 6) with the name typed there.
    private fun saveText(text: String, note: String): String {
        val treeStr = prefs.getString("exp_tree", null)
            ?: throw Exception("choose the save folder in Controller first (button 6)")
        val tree = Uri.parse(treeStr)
        val parentId = DocumentsContract.getTreeDocumentId(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
        var name = (prefs.getString("exp_name", "") ?: "").trim()
        if (name.isEmpty()) name = "claude_replies.txt"
        name = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        if (!name.lowercase().endsWith(".txt")) name += ".txt"
        val append = prefs.getBoolean("exp_append", true)
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val block = "==== " + stamp + (if (note.isNotEmpty()) " (" + note + ")" else "") + " ====\n" + text + "\n\n"
        val bytes = block.toByteArray(Charsets.UTF_8)
        if (append) {
            var doc: Uri? = findChild(tree, parentId, name)
            if (doc == null) {
                doc = DocumentsContract.createDocument(contentResolver, parent, "text/plain", name)
            }
            if (doc != null) {
                try {
                    val os = contentResolver.openOutputStream(doc, "wa")
                    if (os != null) {
                        os.use { it.write(bytes) }
                        return name
                    }
                } catch (e: Exception) {
                    // this storage does not support appending: fall back to numbered files below
                }
            }
        }
        val n = prefs.getInt("exp_counter", 0) + 1
        prefs.edit().putInt("exp_counter", n).apply()
        val usedName = name.substring(0, name.length - 4) + "_" + String.format(Locale.US, "%03d", n) + ".txt"
        val doc2 = DocumentsContract.createDocument(contentResolver, parent, "text/plain", usedName)
            ?: throw Exception("could not create the file")
        val os2 = contentResolver.openOutputStream(doc2, "w") ?: throw Exception("could not write the file")
        os2.use { it.write(bytes) }
        return usedName
    }
}
