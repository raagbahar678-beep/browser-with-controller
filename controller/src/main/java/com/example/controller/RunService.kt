package com.example.controller

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class RunService : Service() {

    private val h = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var overlay: TextView? = null
    private var failed = 0

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val ids = intent.getIntArrayExtra("ids") ?: IntArray(0)
        val nums = intent.getStringArrayListExtra("nums") ?: ArrayList<String>()
        val gap = intent.getIntExtra("gap", 10)
        val pgap = intent.getIntExtra("pgap", 5)
        val send = intent.getBooleanExtra("autosend", true)
        val folder = intent.getStringExtra("folder")
        val txt = intent.getStringExtra("txt")
        if (ids.isEmpty() || folder == null || nums.size != ids.size) {
            stopSelf()
            return START_NOT_STICKY
        }

        startFg()
        showOverlay()
        h.removeCallbacksAndMessages(null)
        failed = 0

        for (k in ids.indices) {
            h.postDelayed({
                setStatus("Opening browser " + ids[k] + "  (" + (k + 1) + "/" + ids.size + ")   tap here = STOP")
                launch(ids[k], nums[k], pgap, send, folder, txt)
            }, k * gap * 1000L)
        }
        h.postDelayed({
            setStatus("All opened" + (if (failed > 0) " (" + failed + " not installed)" else ""))
            h.postDelayed({ stopSelf() }, 8000L)
        }, (ids.size - 1) * gap * 1000L + 3000L)
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ctl", "Controller", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "ctl")
            .setContentTitle("Controller is opening browsers")
            .setContentText("Tap the box on screen to stop")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    // A small box on screen. It also lets this app open other apps from the background
    // and keeps the screen on while the run is going.
    private fun showOverlay() {
        if (overlay != null) return
        val w = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val tv = TextView(this)
        tv.setBackgroundColor(Color.argb(220, 20, 20, 20))
        tv.setTextColor(Color.WHITE)
        tv.textSize = 12f
        tv.setPadding(24, 16, 24, 16)
        tv.text = "Controller starting..."
        tv.setOnClickListener { stopSelf() }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM or Gravity.END
        try {
            w.addView(tv, lp)
            overlay = tv
            wm = w
        } catch (e: Exception) {
        }
    }

    private fun setStatus(s: String) {
        overlay?.text = s
    }

    private fun launch(id: Int, nums: String, pgap: Int, send: Boolean, folder: String, txt: String?) {
        val i = Intent()
        i.component = ComponentName("com.example.myapp.c" + id, "com.example.myapp.MainActivity")
        i.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
        i.putExtra("ap_run", true)
        i.putExtra("ap_nums", nums)
        i.putExtra("ap_gap", pgap)
        i.putExtra("ap_autosend", send)
        i.putExtra("ap_folder", folder)
        if (txt != null) i.putExtra("ap_txt", txt)
        val clip = ClipData.newRawUri("ap", Uri.parse(folder))
        if (txt != null) clip.addItem(ClipData.Item(Uri.parse(txt)))
        i.clipData = clip
        try {
            startActivity(i)
        } catch (e: Exception) {
            failed++
            setStatus("Browser " + id + " is not installed")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        h.removeCallbacksAndMessages(null)
        try {
            val o = overlay
            if (o != null) wm?.removeView(o)
        } catch (e: Exception) {
        }
        overlay = null
        stopForeground(true)
    }
}
