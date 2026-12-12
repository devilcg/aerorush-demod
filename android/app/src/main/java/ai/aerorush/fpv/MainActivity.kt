package ai.aerorush.fpv

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.fpvdroid.app.Engine
import com.fpvdroid.app.RadioStatus
import com.fpvdroid.app.UsbLink
import com.fpvdroid.app.ViewOpts

/**
 * Standalone AERORUSH FPV viewer. Full-screen decoded video + a slide-in menu with channel scan, picture
 * settings, and info.
 *
 * The radio runs on fpvDROID's proven engine (GPL-2.0, reused with attribution) via [com.fpvdroid.app.Native]
 * and [UsbLink] — the same open->USB3 switch->capture->combine->streaming decode->GLES Surface path that works
 * in the fork. setAerorushDecoder(true) selects our own analog decoder. This is why the dongle is recognised on
 * plug-in just like fpvDROID. Our AERORUSH UI drives it.
 */
class MainActivity : Activity(), UsbLink.Events {

    private val engine: Engine = Engine.get()
    private lateinit var link: UsbLink
    private lateinit var settings: Settings
    private lateinit var video: SurfaceView
    private lateinit var menu: ScrollView
    private lateinit var status: TextView
    private lateinit var content: LinearLayout
    private lateinit var scanResults: LinearLayout

    private val ui = Handler(Looper.getMainLooper())
    private var menuOpen = false
    private var tab = 0
    private var viewGiven: ViewOpts? = null
    private var scanOnUp = true          // first radio-up: scan to find a picture, like fpvDROID
    private var testOn = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val BG = 0xEE111418.toInt()
    private val ACCENT = 0xFF2BC4A0.toInt()
    private val DIM = 0xFF3A4048.toInt()

    private fun channelHz() = Channels.freq(settings.band, settings.channel) * 1e6

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        settings = Settings(this)
        engine.init(filesDir.absolutePath + "/aerorush.log")

        val root = FrameLayout(this)

        // Video surface — the native GLES Screen draws decoded frames straight onto it.
        video = SurfaceView(this)
        video.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) { engine.setSurface(h.surface); applyView() }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, ht: Int) = engine.redraw()
            override fun surfaceDestroyed(h: SurfaceHolder) { engine.setSurface(null) }
        })
        video.isClickable = true
        video.setOnClickListener { if (menuOpen) toggleMenu() }
        root.addView(video, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        status = TextView(this).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setTextColor(Color.WHITE); setBackgroundColor(0x66000000); textSize = 13f
            setOnClickListener { toggleMenu() }
        }
        root.addView(status, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))

        menu = buildMenu()
        root.addView(menu, FrameLayout.LayoutParams(dp(300), MATCH_PARENT, Gravity.END))
        menu.visibility = View.GONE

        setContentView(root)
        goImmersive()
        selectTab(0)
        startStatusLoop()

        link = UsbLink(this, engine, this)
        link.start()
    }

    private fun goImmersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) goImmersive()
    }

    private fun toggleMenu() {
        menuOpen = !menuOpen
        menu.visibility = if (menuOpen) View.VISIBLE else View.GONE
    }

    private val running get() = ::link.isInitialized && link.state == UsbLink.State.RUNNING

    // ---------------------------------------------------------------- UsbLink.Events (radio lifecycle)
    override fun onLinkChanged() { ui.post { refreshStatus() } }

    override fun onRadioUp() {
        // Apply our settings, then find a picture — the fork's onRadioUp -> applySignal + resume(scan).
        engine.setAerorushDecoder(true)                  // our own analog decoder
        engine.setPicture(true, true, true)              // comb, smooth lines, low-latency strips
        engine.setGain(-1.0)                             // auto gain
        engine.setDiversity(1)                           // combine both antennas
        engine.setBlindSpotRepair(true)
        engine.setOffsetTuning(false)
        applyView()
        if (testOn) { engine.testCard(true); return }
        if (scanOnUp) { engine.scan(channelHz(), false); scanOnUp = false } else engine.watch(channelHz(), true, false)
    }

    private fun applyView() {
        val v = ViewOpts(4f / 3f, settings.fit, 1f)
        if (v == viewGiven) return
        engine.setView(v); viewGiven = v
    }

    // ---------------------------------------------------------------- menu construction
    private fun buildMenu(): ScrollView {
        val sv = ScrollView(this); sv.setBackgroundColor(BG)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }
        col.addView(title("AERORUSH FPV"))
        col.addView(sub("analog 5.8 GHz · AERORUSH decoder"))
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, dp(10)) }
        tabs.addView(tabButton("SIGNAL", 0)); tabs.addView(tabButton("PICTURE", 1))
        tabs.addView(tabButton("SOURCE", 2)); tabs.addView(tabButton("ABOUT", 3))
        col.addView(tabs)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(content)
        sv.addView(col, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return sv
    }

    private val tabButtons = ArrayList<Button>()
    private fun tabButton(label: String, idx: Int): Button = Button(this).apply {
        text = label; textSize = 12f; isAllCaps = true; setTextColor(Color.WHITE); setBackgroundColor(DIM)
        layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
        setOnClickListener { selectTab(idx) }
        tabButtons.add(this)
    }

    private fun selectTab(idx: Int) {
        tab = idx
        tabButtons.forEachIndexed { i, b -> b.setBackgroundColor(if (i == idx) ACCENT else DIM) }
        content.removeAllViews()
        when (idx) { 0 -> buildSignal(); 1 -> buildPicture(); 2 -> buildSource(); 3 -> buildAbout() }
    }

    // ---------------------------------------------------------------- SIGNAL tab
    private val bandButtons = ArrayList<Button>()
    private val chanButtons = ArrayList<Button>()
    private lateinit var freqLabel: TextView

    private fun buildSignal() {
        bandButtons.clear(); chanButtons.clear()
        content.addView(sectionLabel("BAND"))
        val bandRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Channels.BANDS.forEach { b ->
            bandRow.addView(Button(this).apply {
                text = b; textSize = 13f; setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
                setOnClickListener { settings.band = b; tuneChannel(); refreshSignalHighlights() }
                bandButtons.add(this)
            })
        }
        content.addView(bandRow)

        content.addView(sectionLabel("CHANNEL"))
        for (r in 0..1) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(2), 0, dp(2)) }
            for (c in 0..3) {
                val ch = r * 4 + c
                row.addView(Button(this).apply {
                    text = (ch + 1).toString(); textSize = 13f; setTextColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
                    setOnClickListener { settings.channel = ch; tuneChannel(); refreshSignalHighlights() }
                    chanButtons.add(this)
                })
            }
            content.addView(row)
        }

        freqLabel = TextView(this).apply {
            setTextColor(ACCENT); textSize = 22f; setTypeface(null, Typeface.BOLD); setPadding(0, dp(12), 0, dp(8))
        }
        content.addView(freqLabel)

        content.addView(Button(this).apply {
            text = "SCAN ALL BANDS"; textSize = 13f; setTextColor(Color.BLACK); setBackgroundColor(ACCENT)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(6), 0, dp(6)) }
            setOnClickListener { runScan() }
        })
        scanResults = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(scanResults)

        refreshSignalHighlights()
    }

    private fun refreshSignalHighlights() {
        bandButtons.forEach { it.setBackgroundColor(if (it.text == settings.band) ACCENT else DIM) }
        chanButtons.forEachIndexed { i, b -> b.setBackgroundColor(if (i == settings.channel) ACCENT else DIM) }
        if (::freqLabel.isInitialized)
            freqLabel.text = "${settings.band}${settings.channel + 1}   ${Channels.freq(settings.band, settings.channel)} MHz"
    }

    /** Lock + decode the chosen channel (the fork's watch). No-op until the radio is up. */
    private fun tuneChannel() {
        testOn = false
        if (running) engine.watch(channelHz(), true, false)
    }

    /** Sweep + auto-lock the strongest analog channel (the fork's scan); results shown as tappable pilots. */
    private fun runScan() {
        testOn = false
        scanResults.removeAllViews()
        if (!running) { scanResults.addView(sectionLabel("plug in the dongle first")); return }
        scanResults.addView(sectionLabel("scanning…"))
        engine.scan(channelHz(), false)
    }

    private fun showPilots(st: RadioStatus) {
        if (tab != 0 || !::scanResults.isInitialized) return
        if (st.pilots.isEmpty()) return
        scanResults.removeAllViews()
        scanResults.addView(sectionLabel("FOUND CHANNELS — tap to watch"))
        st.pilots.sortedByDescending { it.snrDb }.take(8).forEach { pl ->
            val mhz = Math.round(pl.mhz).toInt()
            val label = (pl.name.ifEmpty { "$mhz MHz" }) + "   ${mhz} MHz"
            scanResults.addView(Button(this).apply {
                text = label; textSize = 12f; setTextColor(Color.WHITE); setBackgroundColor(DIM)
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(2), 0, dp(2)) }
                setOnClickListener { if (running) engine.watch(pl.mhz * 1e6, true, false) }
            })
        }
    }

    // ---------------------------------------------------------------- PICTURE tab
    private var comb = true
    private fun buildPicture() {
        content.addView(sectionLabel("DECODER"))
        content.addView(TextView(this).apply {
            text = "AERORUSH (our analog decoder)"; setTextColor(Color.WHITE); textSize = 15f; setPadding(0, 0, 0, dp(10))
        })
        content.addView(Switch(this).apply {
            text = "  Comb filter (sharper colour)"; setTextColor(Color.WHITE); textSize = 15f; isChecked = comb
            setPadding(0, dp(6), 0, dp(6))
            setOnCheckedChangeListener { _, v -> comb = v; engine.setPicture(comb, true, true) }
        })
        content.addView(sectionLabel("FIT"))
        val fitRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = listOf("Fit", "Fill", "Stretch"); val btns = ArrayList<Button>()
        labels.forEachIndexed { i, l ->
            fitRow.addView(Button(this).apply {
                text = l; textSize = 12f; setTextColor(Color.WHITE)
                setBackgroundColor(if (settings.fit == i) ACCENT else DIM)
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
                setOnClickListener {
                    settings.fit = i; applyView()
                    btns.forEachIndexed { j, b -> b.setBackgroundColor(if (j == i) ACCENT else DIM) }
                }
                btns.add(this)
            })
        }
        content.addView(fitRow)
    }

    // ---------------------------------------------------------------- SOURCE tab
    private lateinit var srcStatus: TextView
    private fun buildSource() {
        content.addView(sectionLabel("RADIO"))
        srcStatus = TextView(this).apply { setTextColor(0xFFC7CDD4.toInt()); textSize = 13f; setPadding(0, dp(4), 0, dp(10)) }
        content.addView(srcStatus)
        content.addView(Button(this).apply {
            text = "TRY AGAIN"; textSize = 12f; setTextColor(Color.WHITE); setBackgroundColor(DIM)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(2), 0, dp(6)) }
            setOnClickListener { if (::link.isInitialized) link.retryNow() }
        })
        content.addView(Switch(this).apply {
            text = "  Test picture (no dongle)"; setTextColor(Color.WHITE); textSize = 15f; isChecked = testOn
            setPadding(0, dp(6), 0, dp(6))
            setOnCheckedChangeListener { _, v -> testOn = v; if (running) engine.testCard(v) }
        })
        refreshStatus()
    }

    // ---------------------------------------------------------------- ABOUT tab
    private fun buildAbout() {
        content.addView(TextView(this).apply {
            setTextColor(0xFFC7CDD4.toInt()); textSize = 13f; setPadding(0, dp(4), 0, 0)
            text = "AERORUSH FPV\n\n" +
                "Analog 5.8 GHz FPV viewer. The radio runs on the fpvDROID engine (RTL8812BU SDR over " +
                "wifi-sdr/devourer, GPL-2.0, attributed): plug the dongle in via USB-OTG and it is found " +
                "automatically, switched to USB 3, and brought up.\n\n" +
                "The picture is produced by the AERORUSH analog decoder (setAerorushDecoder).\n\n" +
                "SIGNAL: pick a band/channel or Scan to find the strongest. PICTURE: comb filter + fit.\n\n" +
                "License: GPL-2.0-or-later."
        })
    }

    // ---------------------------------------------------------------- status
    private fun startStatusLoop() {
        val tick = object : Runnable {
            override fun run() { refreshStatus(); ui.postDelayed(this, 300) }
        }
        ui.post(tick)
    }

    private fun refreshStatus() {
        val f = Channels.freq(settings.band, settings.channel)
        val st = if (running) runCatching { RadioStatus.parse(engine.status()) }.getOrNull() else null
        val line = when {
            !::link.isInitialized -> "starting…"
            link.state != UsbLink.State.RUNNING -> link.message.ifEmpty { link.state.name }
            st == null -> "radio up"
            st.video?.locked == true -> "locked ${Math.round(st.watchHz / 1e6).toInt()} MHz ${st.video!!.std}"
            st.mode == RadioStatus.Mode.SCAN -> "scanning… ${st.scanStep}/${st.scanSteps}"
            else -> "radio up"
        }
        status.text = "AERORUSH FPV   ·   ${settings.band}${settings.channel + 1} ${f}MHz   ·   $line   ·   ☰"
        if (::srcStatus.isInitialized && tab == 2)
            srcStatus.text = if (::link.isInitialized) "${link.state.name}: ${link.message}" else "starting…"
        if (st != null) showPilots(st)
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        if (::link.isInitialized) link.stop()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- small view helpers
    private fun title(t: String) = TextView(this).apply {
        text = t; setTextColor(Color.WHITE); textSize = 20f; setTypeface(null, Typeface.BOLD)
    }
    private fun sub(t: String) = TextView(this).apply { text = t; setTextColor(0xFF8A929A.toInt()); textSize = 12f }
    private fun sectionLabel(t: String) = TextView(this).apply {
        text = t; setTextColor(ACCENT); textSize = 11f; isAllCaps = true; setPadding(0, dp(12), 0, dp(4))
    }
}
