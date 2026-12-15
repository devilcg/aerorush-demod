// SPDX-License-Identifier: GPL-2.0-or-later
// route 3 / goggles2: starts and stops the DJI Goggles 2 output. Watches USB; when the goggles are plugged in it
// asks for permission if needed, then runs a GogglesSink — which encodes the native SDR picture (drawn into the
// encoder's input surface) and sends it to the goggles in Virtual Flight. Status also goes to logcat (tag fpvGoggles).
package com.fpvdroid.app

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.fpvdroid.goggles.GogglesSink

class GogglesOutput(private val ctx: Context, private val appLog: (String) -> Unit) {
    private val usb = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private val permAction = "com.fpvdroid.app.USB_PERMISSION_GOGGLES"
    private val ui = Handler(Looper.getMainLooper())
    private var sink: GogglesSink? = null
    private var started = false
    private var askedFor: String? = null    // the device a permission request is out for (no second dialog)
    private var lastRecPath: String? = null // the MP4 being recorded now, exported to the gallery when it stops
    private var w = GogglesSink.WIDTH        // the encoded resolution sent to the goggles (changeable from the menu)
    private var h = GogglesSink.HEIGHT
    private var fps = GogglesSink.FPS        // encode frame rate (30 default; 60 = field rate, lower latency)

    /** Change the encoded resolution / frame rate; if the output is running, restart it so the new values take effect. */
    fun setSize(width: Int, height: Int, frameRate: Int = fps) {
        if (width == w && height == h && frameRate == fps) return
        w = width; h = height; fps = frameRate
        say("Goggles output set to ${w}x$h @ ${fps} fps.")
        if (sink != null) { sink?.stop(); sink = null; tryStart() }
    }

    private fun say(s: String) {
        Log.i("fpvGoggles", s)
        appLog(s)
    }

    private val permReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == permAction) {
                askedFor = null
                say("USB permission result for the goggles; trying to start.")
                tryStart()
            }
        }
    }

    // Plugging the goggles in while the app is already running does not re-run onResume, so watch USB directly.
    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> { say("USB device attached."); tryStart() }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (GogglesSink.djiDevices(usb).isEmpty()) {
                        say("Goggles unplugged; stopping output.")
                        sink?.stop(); sink = null
                    }
                }
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun start() {
        if (!started) {
            started = true
            val attach = IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(usbReceiver, attach, Context.RECEIVER_EXPORTED)
                ctx.registerReceiver(permReceiver, IntentFilter(permAction), Context.RECEIVER_NOT_EXPORTED)
            } else {
                ctx.registerReceiver(usbReceiver, attach)
                ctx.registerReceiver(permReceiver, IntentFilter(permAction))
            }
            say("Goggles output watching USB.")
        }
        tryStart()
    }

    /** Start/stop recording the goggle stream to an MP4 in the app's files folder. Returns the file path when it
     *  starts, or null when it stops (or there's no active goggle session to tap). */
    fun toggleRecording(): String? {
        val s = sink ?: run { say("Connect the goggles first — recording taps the stream sent to them."); return null }
        if (s.isRecording()) {
            s.stopRecording()
            // The MP4 is written to the app's private folder first (the muxer needs a plain path), then moved into
            // the gallery (DCIM/AERORUSH) so it shows up in Photos and the "View recordings" button finds it.
            val done = lastRecPath
            lastRecPath = null
            if (done != null) exportToGallery(done) else say("Recording stopped.")
            return null
        }
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val name = "aerorush-" +
            java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) + ".mp4"
        val path = java.io.File(dir, name).absolutePath
        lastRecPath = path
        s.startRecording(path)
        say("Recording started.")
        return path
    }

    /** Move a finished MP4 from the app's private folder into the gallery (DCIM/AERORUSH) via MediaStore (API 29+),
     *  then delete the private copy. Runs off the UI thread; reports the outcome when done. */
    private fun exportToGallery(path: String) {
        val report: (String) -> Unit = { msg -> ui.post { say(msg) } }
        Thread {
            val src = java.io.File(path)
            if (!src.exists() || src.length() == 0L) { report("Recording stopped (empty, nothing saved)."); return@Thread }
            try {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, src.name)
                    put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_DCIM + "/AERORUSH")
                    put(android.provider.MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = ctx.contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: run { report("Couldn't save to gallery; recording kept at $path"); return@Thread }
                resolver.openOutputStream(uri).use { out ->
                    if (out == null) { report("Couldn't save to gallery; recording kept at $path"); return@Thread }
                    src.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(android.provider.MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                src.delete()
                report("Recording saved to gallery (DCIM/AERORUSH).")
            } catch (e: Exception) {
                report("Couldn't save to gallery (${e.message}); recording kept at $path")
            }
        }.start()
    }

    fun isRecording(): Boolean = sink?.isRecording() ?: false

    private fun tryStart() {
        if (!started || sink != null) return
        val all = GogglesSink.djiDevices(usb)
        if (all.isEmpty()) { say("No DJI goggles on USB yet."); return }
        val d = all.first()
        say("Found DJI goggles ${"%04x:%04x".format(d.vendorId, d.productId)} ${d.deviceName}; permission=${usb.hasPermission(d)}.")
        if (!usb.hasPermission(d)) {
            if (askedFor == d.deviceName) return
            askedFor = d.deviceName
            val pi = PendingIntent.getBroadcast(
                ctx, 0, Intent(permAction).setPackage(ctx.packageName),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            usb.requestPermission(d, pi)
            say("Asked for USB permission for the goggles.")
            return
        }
        try {
            val s = GogglesSink(usb, d, w, h, fps, ::say) { why ->
                ui.post {
                    say("Goggles output stopped: $why")
                    sink = null
                    // Auto-retry: the goggles handshake fails until the pilot opens More > DJI Virtual Flight. Keep
                    // re-trying every 2 s while the goggles are still on USB, so it connects by itself (no manual toggle).
                    if (started && GogglesSink.djiDevices(usb).isNotEmpty()) ui.postDelayed({ tryStart() }, 2000)
                }
            }
            s.start()
            sink = s
            say("Goggles output started.")
        } catch (e: Exception) {
            say("Goggles output could not start: ${e.message}")
        }
    }

    fun stop() {
        if (!started) return
        started = false
        try { ctx.unregisterReceiver(usbReceiver) } catch (e: IllegalArgumentException) { }
        try { ctx.unregisterReceiver(permReceiver) } catch (e: IllegalArgumentException) { }
        sink?.stop()
        sink = null
        askedFor = null
    }
}
