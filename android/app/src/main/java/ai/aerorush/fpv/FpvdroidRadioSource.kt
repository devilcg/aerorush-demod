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
 * Real SDR source driven by fpvDROID's proven radio engine ([RadioNative]). We do the Android USB-host plumbing
 * and hand the usbfs fd to the native Radio, which captures, combines antennas, and runs the streaming analog
 * decoder on its own thread; we poll finished frames.
 *
 * Crucially this mirrors the fork's open sequence: the RTL8812BU enumerates as USB 2, and video needs the
 * SuperSpeed (USB 3) switch. So we usb3Switch(fd) first; on "Requested" the dongle re-enumerates and we reopen
 * the new device, then Radio.open(fd). Skipping the switch is why the engine refused the dongle before.
 */
class FpvdroidRadioSource(private val ctx: Context, private val onStatus: (String) -> Unit = {}) : RadioSource {

    override val name = "USB SDR (AERORUSH engine)"
    override val sampleRate = 20_000_000.0        // the radio engine owns the real rate; informational only

    private val usb get() = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "aerorush-usb").apply { isDaemon = true } }
    private var conn: UsbDeviceConnection? = null
    @Volatile private var opened = false
    private var switchRequests = 0
    private var tunedFreq = 5917

    private val ACTION_PERM = "ai.aerorush.fpv.USB_PERMISSION"
    private var receiver: BroadcastReceiver? = null

    override val providesFrames get() = true
    override val locked: Boolean get() = opened && RadioNative.frameH() > 0
    override val frameW: Int get() = if (opened) RadioNative.frameW() else 0
    override val frameH: Int get() = if (opened) RadioNative.frameH() else 0

    // RTL8812BU: Realtek's own id, plus TP-Link Archer T4U v3 / T3U / T3U Plus (same chip).
    private fun ours(d: UsbDevice) =
        (d.vendorId == 0x0BDA && d.productId == 0xB812) ||
            (d.vendorId == 0x2357 && d.productId in setOf(0x0115, 0x012D, 0x0138))

    override fun open() {
        if (!RadioNative.available) { onStatus("SDR backend not in this build"); return }
        switchRequests = 0
        connect()
    }

    /** Find the dongle, ensure permission, then bring the radio up (with the USB 3 switch). */
    private fun connect() {
        val dev = usb.deviceList.values.firstOrNull { ours(it) }
        if (dev == null) { onStatus("No Realtek dongle found — plug it in via USB-OTG"); return }
        if (!usb.hasPermission(dev)) { requestPermission(dev); return }
        bringUp(dev)
    }

    private fun bringUp(dev: UsbDevice) {
        val c = usb.openDevice(dev) ?: run { onStatus("Can't open the adapter — another app may be using it"); return }
        conn = c
        val fd = c.fileDescriptor
        onStatus("Opening ${hex(dev.vendorId)}:${hex(dev.productId)}…")
        worker.execute {
            // USB 3 switch first (the fork's step we were missing). "Requested" => re-enumerating: reopen the new device.
            val sw = if (switchRequests < MAX_SWITCH) RadioNative.usb3Switch(fd) else "skipped"
            if (sw.startsWith("Requested", ignoreCase = true)) {
                ui.post {
                    switchRequests++
                    c.close(); conn = null
                    onStatus("Switching to USB 3…")
                    awaitSwitch()
                }
                return@execute
            }
            val err = RadioNative.open(fd)
            val ss = err.isEmpty() && RadioNative.superspeed()
            ui.post {
                if (err.isEmpty()) {
                    opened = true
                    onStatus(if (ss) "Connected (USB 3) — tap Scan" else "Connected (USB 2, too slow for video) — replug")
                } else {
                    opened = false
                    c.close(); conn = null
                    onStatus("Radio open failed: $err")
                }
            }
        }
    }

    /** After a USB 3 switch the dongle drops off the bus and comes back as a SuperSpeed device; reopen it. */
    private fun awaitSwitch() {
        val deadline = SystemClock.elapsedRealtime() + SWITCH_WAIT_MS
        val poll = object : Runnable {
            override fun run() {
                if (usb.deviceList.values.any { ours(it) }) { connect(); return }
                if (SystemClock.elapsedRealtime() >= deadline) {
                    onStatus("No dongle after the USB 3 switch — unplug and replug"); return
                }
                ui.postDelayed(this, 1000)
            }
        }
        ui.postDelayed(poll, 1200)   // give it a moment to leave the bus first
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
        if (opened) { RadioNative.close(); opened = false }
        unregister()
        conn?.close(); conn = null
        onStatus("Disconnected")
    }

    /** Radio engine: sweep + auto-lock the strongest analog channel (connect→scan→lock, like the fork). */
    override fun scan(freqsMhz: IntArray): IntArray {
        if (opened) RadioNative.scan(0.0)
        return IntArray(freqsMhz.size)
    }

    /** Lock + decode a specific channel (what the fork does when you tap the strongest channel). */
    override fun watch(freqMhz: Int) {
        tunedFreq = freqMhz
        if (opened) RadioNative.watch(freqMhz * 1e6)
    }

    override fun tune(freqMhz: Int) = watch(freqMhz)

    override fun readFrame(out: IntArray): Boolean = opened && RadioNative.getFrame(out)

    override fun readIq(out: ShortArray): Int = 0   // push model: the engine owns capture+decode

    private fun hex(v: Int) = "0x%04X".format(v)

    private companion object {
        const val MAX_SWITCH = 2          // a USB 2–only port would otherwise bounce forever
        const val SWITCH_WAIT_MS = 14000L // re-enumeration can take well over 4 s on some controllers
    }
}
