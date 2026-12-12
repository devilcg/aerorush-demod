package ai.aerorush.fpv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executors

/**
 * Real SDR source over USB (RTL8812BU / Realtek 88xx raw-IQ dongle).
 *
 * OURS: the Android USB-host plumbing — discovery, runtime permission, the USB 3 (SuperSpeed) switch so
 * 20 MS/s can stream, open, and handing the usbfs fd to the native bridge. The chip bring-up, tuning and
 * IQ streaming are done by kepyur/wifi-sdr behind [SdrNative], opened by fd via libusb_wrap_sys_device.
 * Nothing here comes from fpvDROID — the USB 3 switch is kepyur's own helper.
 *
 * The 8812BU enumerates as USB 2 (≈5 MS/s max, too low for colour). So before opening we switch it to
 * SuperSpeed; it re-enumerates, and we reopen the new device, then stream at 20 MS/s.
 */
class UsbSdrSource(private val ctx: Context, private val onStatus: (String) -> Unit = {}) : RadioSource {

    override val name = "USB SDR (RTL8812BU)"

    private val VENDOR_REALTEK = 0x0BDA
    private val rateSel = 2                        // 20 MS/s — enough for the 4.43 MHz colour subcarrier (needs USB 3)
    override val sampleRate = SdrNative.sampleRate(2)

    private val usb get() = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "aerorush-usb").apply { isDaemon = true } }
    private var conn: UsbDeviceConnection? = null
    private var handle = -1
    @Volatile private var streaming = false
    private var switchRequests = 0
    private var tunedFreq = 5917

    private val ACTION_PERM = "ai.aerorush.fpv.USB_PERMISSION"
    private var receiver: BroadcastReceiver? = null

    override val locked: Boolean get() = streaming

    private fun ours(d: UsbDevice) =
        d.vendorId == VENDOR_REALTEK ||
            (d.vendorId == 0x2357 && d.productId in setOf(0x0115, 0x012D, 0x0138))   // TP-Link Archer T4U/T3U (same chip)

    override fun open() {
        switchRequests = 0
        connect()
    }

    private fun connect() {
        val dev = usb.deviceList.values.firstOrNull { ours(it) }
        if (dev == null) { onStatus("No Realtek dongle found — plug it in via USB-OTG"); return }
        if (!usb.hasPermission(dev)) { requestPermission(dev); return }
        bringUp(dev)
    }

    private fun bringUp(dev: UsbDevice) {
        val c = usb.openDevice(dev) ?: run { onStatus("Could not open device"); return }
        conn = c
        val fd = c.fileDescriptor
        onStatus("Opening ${hex(dev.vendorId)}:${hex(dev.productId)}…")
        worker.execute {
            // USB 3 switch first so 20 MS/s can stream. "Requested" => re-enumerating: reopen the new device.
            val sw = if (switchRequests < MAX_SWITCH) SdrNative.usb3Switch(fd) else "skipped"
            if (sw.startsWith("Requested", ignoreCase = true)) {
                ui.post {
                    switchRequests++
                    c.close(); conn = null
                    onStatus("Switching to USB 3…")
                    awaitSwitch()
                }
                return@execute
            }
            val h = SdrNative.open(fd, dev.vendorId, dev.productId, tunedFreq * 1e6, rateSel, 30.0)
            ui.post {
                handle = h
                if (h >= 0) {
                    streaming = true
                    onStatus("Streaming ${hex(dev.vendorId)}:${hex(dev.productId)} @ ${(sampleRate / 1e6).toInt()} MS/s")
                } else {
                    c.close(); conn = null
                    onStatus("Dongle open but stream failed (code $h)")
                }
            }
        }
    }

    private fun awaitSwitch() {
        val deadline = SystemClock.elapsedRealtime() + SWITCH_WAIT_MS
        val poll = object : Runnable {
            override fun run() {
                if (usb.deviceList.values.any { ours(it) }) { connect(); return }
                if (SystemClock.elapsedRealtime() >= deadline) { onStatus("No dongle after USB 3 switch — replug"); return }
                ui.postDelayed(this, 1000)
            }
        }
        ui.postDelayed(poll, 1200)
    }

    private fun requestPermission(dev: UsbDevice) {
        onStatus("Requesting USB permission…")
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_IMMUTABLE else 0
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ACTION_PERM).setPackage(ctx.packageName), flags)
        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action != ACTION_PERM) return
                val granted = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                unregister()
                if (granted) connect() else onStatus("USB permission denied")
            }
        }
        val filter = IntentFilter(ACTION_PERM)
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") ctx.registerReceiver(receiver, filter)
        usb.requestPermission(dev, pi)
    }

    private fun unregister() { receiver?.let { runCatching { ctx.unregisterReceiver(it) } }; receiver = null }

    override fun close() {
        ui.removeCallbacksAndMessages(null)
        streaming = false
        if (handle >= 0) { SdrNative.close(handle); handle = -1 }
        unregister()
        conn?.close(); conn = null
        onStatus("Disconnected")
    }

    override fun tune(freqMhz: Int) {
        tunedFreq = freqMhz
        if (streaming && handle >= 0) SdrNative.tune(handle, freqMhz * 1e6)
    }

    override fun readIq(out: ShortArray): Int {
        if (!streaming || handle < 0) return 0
        return SdrNative.read(handle, out)
    }

    override fun scan(freqsMhz: IntArray): IntArray {
        if (!streaming || handle < 0) return IntArray(freqsMhz.size)
        val buf = ShortArray(32768)
        return IntArray(freqsMhz.size) { k ->
            SdrNative.tune(handle, freqsMhz[k] * 1e6)
            val n = SdrNative.read(handle, buf)
            if (n <= 0) 0 else {
                var acc = 0.0; var j = 0
                while (j < n * 2) { val v = buf[j].toInt(); acc += (v * v).toDouble(); j++ }
                (20 * Math.log10(Math.sqrt(acc / (n * 2)) + 1) * 3).toInt().coerceIn(0, 100)
            }
        }
    }

    private fun hex(v: Int) = "0x%04X".format(v)

    private companion object {
        const val MAX_SWITCH = 2
        const val SWITCH_WAIT_MS = 14000L
    }
}
