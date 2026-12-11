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

/**
 * Real SDR source over USB (RTL8812BU / Realtek 88xx raw-IQ dongle).
 *
 * OURS: the Android USB-host plumbing — discovery, runtime permission, open, and handing the usbfs
 * file descriptor to the native bridge. The chip bring-up, tuning and IQ streaming are done by the
 * reused GPL stack (wifi-sdr + devourer) behind [SdrNative], opened by fd via libusb_wrap_sys_device.
 *
 * Until the native backend is built (see docs/SDR-INTEGRATION.md), [SdrNative.open] returns a negative
 * handle: this source opens the device and reports status, but yields no samples, so the app stays on
 * the synthetic source.
 */
class UsbSdrSource(private val ctx: Context, private val onStatus: (String) -> Unit = {}) : RadioSource {

    override val name = "USB SDR (RTL8812BU)"

    private val VENDOR_REALTEK = 0x0BDA
    private val rateSel = 4                       // 5 MS/s continuous on the 8812BU (USB2)
    override val sampleRate = SdrNative.sampleRate(4)

    private val usb get() = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private var conn: UsbDeviceConnection? = null
    private var handle = -1
    @Volatile private var streaming = false
    private var tunedFreq = 5917

    private val ACTION_PERM = "ai.aerorush.fpv.USB_PERMISSION"
    private var receiver: BroadcastReceiver? = null

    override val locked: Boolean get() = streaming

    override fun open() {
        val dev = usb.deviceList.values.firstOrNull { it.vendorId == VENDOR_REALTEK }
        if (dev == null) { onStatus("No Realtek dongle found — plug it in via USB-OTG"); return }
        if (usb.hasPermission(dev)) openDevice(dev) else requestPermission(dev)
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
                if (granted) openDevice(dev) else onStatus("USB permission denied")
            }
        }
        val filter = IntentFilter(ACTION_PERM)
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") ctx.registerReceiver(receiver, filter)
        usb.requestPermission(dev, pi)
    }

    private fun unregister() { receiver?.let { runCatching { ctx.unregisterReceiver(it) } }; receiver = null }

    private fun openDevice(dev: UsbDevice) {
        val c = usb.openDevice(dev) ?: run { onStatus("Could not open device"); return }
        conn = c
        // Android path: hand the usbfs fd to the native stack (libusb_wrap_sys_device).
        handle = SdrNative.open(c.fileDescriptor, dev.vendorId, dev.productId,
            tunedFreq * 1e6, rateSel, 30.0)
        if (handle >= 0) {
            streaming = true
            onStatus("Streaming ${hex(dev.vendorId)}:${hex(dev.productId)} @ ${(sampleRate / 1e6)} MS/s")
        } else {
            onStatus("Dongle open (${hex(dev.vendorId)}:${hex(dev.productId)}) — native SDR backend not built yet")
        }
    }

    override fun close() {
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
}
