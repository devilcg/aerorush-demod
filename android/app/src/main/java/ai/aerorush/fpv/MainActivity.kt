package ai.aerorush.fpv

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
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

/**
 * Standalone AERORUSH FPV viewer. Full-screen decoded video + a slide-in menu with channel scan,
 * picture settings, and info. UI written from scratch (not derived from any other app); the picture
 * and the signal both come from our own decoder and synthesiser via [RadioSource].
 */
class MainActivity : Activity() {

    private lateinit var settings: Settings
    private lateinit var view: DecoderView
    private val synthetic = SyntheticRadioSource()
    private var usbSource: FpvdroidRadioSource? = null
    private lateinit var menu: ScrollView
    private lateinit var status: TextView
    private lateinit var content: LinearLayout
    private lateinit var scanResults: LinearLayout

    private val ui = Handler(Looper.getMainLooper())
    private var menuOpen = false
    private var tab = 0 // 0 signal, 1 picture, 2 about

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val BG = 0xEE111418.toInt()
    private val ACCENT = 0xFF2BC4A0.toInt()
    private val DIM = 0xFF3A4048.toInt()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        settings = Settings(this)

        val root = FrameLayout(this)

        view = DecoderView(this).apply {
            source = synthetic
            color = settings.color
            fit = settings.fit
        }
        synthetic.color = settings.color
        view.isClickable = true
        view.setOnClickListener { if (menuOpen) toggleMenu() }   // tap video to dismiss the menu
        root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // top status strip (tap toggles menu)
        status = TextView(this).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setTextColor(Color.WHITE)
            setBackgroundColor(0x66000000)
            textSize = 13f
            setOnClickListener { toggleMenu() }
        }
        root.addView(status, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))

        // menu panel (right, hidden initially)
        menu = buildMenu()
        root.addView(menu, FrameLayout.LayoutParams(dp(300), MATCH_PARENT, Gravity.END).apply {
            // start off-screen
        })
        menu.visibility = View.GONE

        setContentView(root)
        goImmersive()
        applyChannel()
        selectTab(0)
        startStatusLoop()
    }

    /** Hide the system status/nav bars so the phone's clock/Wi-Fi don't overlap our top strip. */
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
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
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

    // ---- menu construction ----------------------------------------------------------------------
    private fun buildMenu(): ScrollView {
        val sv = ScrollView(this)
        sv.setBackgroundColor(BG)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }

        col.addView(title("AERORUSH FPV"))
        col.addView(sub("analog 5.8 GHz · clean-room decoder"))

        // tab row
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, dp(10)) }
        tabs.addView(tabButton("SIGNAL", 0))
        tabs.addView(tabButton("PICTURE", 1))
        tabs.addView(tabButton("SOURCE", 2))
        tabs.addView(tabButton("ABOUT", 3))
        col.addView(tabs)

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(content)

        sv.addView(col, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return sv
    }

    private val tabButtons = ArrayList<Button>()
    private fun tabButton(label: String, idx: Int): Button = Button(this).apply {
        text = label; textSize = 12f; isAllCaps = true
        setTextColor(Color.WHITE); setBackgroundColor(DIM)
        layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
        setOnClickListener { selectTab(idx) }
        tabButtons.add(this)
    }

    private fun selectTab(idx: Int) {
        tab = idx
        tabButtons.forEachIndexed { i, b -> b.setBackgroundColor(if (i == idx) ACCENT else DIM) }
        content.removeAllViews()
        when (idx) {
            0 -> buildSignal()
            1 -> buildPicture()
            2 -> buildSource()
            3 -> buildAbout()
        }
    }

    // ---- SIGNAL tab (band / channel / scan) -----------------------------------------------------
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
                setOnClickListener { settings.band = b; applyChannel(); refreshSignalHighlights() }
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
                    setOnClickListener { settings.channel = ch; applyChannel(); refreshSignalHighlights() }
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
        updateFreqLabel()
    }

    private fun refreshSignalHighlights() {
        bandButtons.forEach { it.setBackgroundColor(if (it.text == settings.band) ACCENT else DIM) }
        chanButtons.forEachIndexed { i, b -> b.setBackgroundColor(if (i == settings.channel) ACCENT else DIM) }
        updateFreqLabel()
    }

    private fun updateFreqLabel() {
        if (::freqLabel.isInitialized)
            freqLabel.text = "${settings.band}${settings.channel + 1}   ${Channels.freq(settings.band, settings.channel)} MHz"
    }

    private fun applyChannel() {
        val f = Channels.freq(settings.band, settings.channel)
        view.source.tune(f)   // synthetic: retune generator; radio engine: lock + decode this channel
    }

    private fun runScan() {
        scanResults.removeAllViews()
        val busy = sectionLabel("scanning…"); scanResults.addView(busy)
        val src = view.source
        if (src.providesFrames) {
            // Radio engine: sweep + auto-lock the strongest analog channel (connect→scan→lock, like the fork).
            Thread {
                src.scan(Channels.all().map { it.third }.toIntArray())
                ui.post {
                    scanResults.removeAllViews()
                    scanResults.addView(sectionLabel(
                        if (src.locked) "LOCKED — open the VIDEO tab" else "scanning… tap a channel to lock manually"))
                }
            }.start()
            return
        }
        Thread {
            val all = Channels.all()
            val freqs = all.map { it.third }.toIntArray()
            val rssi = synthetic.scan(freqs)
            val ranked = all.indices.sortedByDescending { rssi[it] }.take(8)
            ui.post {
                scanResults.removeAllViews()
                scanResults.addView(sectionLabel("STRONGEST CHANNELS"))
                ranked.forEach { i ->
                    val (b, ch, f) = all[i]
                    scanResults.addView(rssiRow("$b${ch + 1}  $f", rssi[i]) {
                        settings.band = b; settings.channel = ch; applyChannel(); refreshSignalHighlights()
                    })
                }
            }
        }.start()
    }

    private fun rssiRow(label: String, rssi: Int, onTap: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3)); setOnClickListener { onTap() }
        }
        row.addView(TextView(this).apply { text = label; setTextColor(Color.WHITE); textSize = 12f; width = dp(92) })
        val barBg = LinearLayout(this).apply { setBackgroundColor(0xFF23282E.toInt()) }
        val bar = View(this).apply { setBackgroundColor(if (rssi > 60) ACCENT else 0xFFB7883A.toInt()) }
        barBg.addView(bar, LinearLayout.LayoutParams(0, dp(12), rssi.toFloat()))
        barBg.addView(View(this), LinearLayout.LayoutParams(0, dp(12), (100 - rssi).toFloat()))
        row.addView(barBg, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(8), 0, dp(6), 0) })
        row.addView(TextView(this).apply { text = rssi.toString(); setTextColor(0xFFAAB2BA.toInt()); textSize = 11f })
        return row
    }

    // ---- PICTURE tab ----------------------------------------------------------------------------
    private fun buildPicture() {
        content.addView(sectionLabel("DECODER"))
        content.addView(TextView(this).apply {
            text = "AERORUSH (clean-room)"; setTextColor(Color.WHITE); textSize = 15f; setPadding(0, 0, 0, dp(10))
        })

        content.addView(Switch(this).apply {
            text = "  Colour"; setTextColor(Color.WHITE); textSize = 15f; isChecked = settings.color
            setPadding(0, dp(6), 0, dp(6))
            setOnCheckedChangeListener { _, v -> settings.color = v; view.color = v; synthetic.color = v }
        })

        content.addView(sectionLabel("FIT"))
        val fitRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = listOf("Fit", "Fill", "Stretch")
        val btns = ArrayList<Button>()
        labels.forEachIndexed { i, l ->
            fitRow.addView(Button(this).apply {
                text = l; textSize = 12f; setTextColor(Color.WHITE)
                setBackgroundColor(if (settings.fit == i) ACCENT else DIM)
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
                setOnClickListener {
                    settings.fit = i; view.fit = i
                    btns.forEachIndexed { j, b -> b.setBackgroundColor(if (j == i) ACCENT else DIM) }
                }
                btns.add(this)
            })
        }
        content.addView(fitRow)
    }

    // ---- SOURCE tab (synthetic vs USB SDR) ------------------------------------------------------
    private lateinit var srcStatus: TextView
    private val srcButtons = ArrayList<Button>()

    private fun buildSource() {
        srcButtons.clear()
        content.addView(sectionLabel("SIGNAL SOURCE"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Button(this).apply {
            text = "Synthetic"; textSize = 12f; setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
            setOnClickListener { useSynthetic() }
            srcButtons.add(this)
        })
        row.addView(Button(this).apply {
            text = "USB SDR"; textSize = 12f; setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
            setOnClickListener { useUsb() }
            srcButtons.add(this)
        })
        content.addView(row)

        srcStatus = TextView(this).apply {
            setTextColor(0xFFC7CDD4.toInt()); textSize = 12f; setPadding(0, dp(10), 0, 0)
        }
        content.addView(srcStatus)
        refreshSourceHighlights()
    }

    private fun refreshSourceHighlights() {
        val onUsb = view.source is FpvdroidRadioSource
        if (srcButtons.size == 2) {
            srcButtons[0].setBackgroundColor(if (!onUsb) ACCENT else DIM)
            srcButtons[1].setBackgroundColor(if (onUsb) ACCENT else DIM)
        }
        if (::srcStatus.isInitialized && !onUsb) srcStatus.text = "Synthetic generator — colour bars, no hardware needed."
    }

    private fun useSynthetic() {
        usbSource?.close()
        view.source = synthetic
        refreshSourceHighlights()
    }

    private fun useUsb() {
        val src = usbSource ?: FpvdroidRadioSource(applicationContext) { msg ->
            ui.post { if (::srcStatus.isInitialized) srcStatus.text = "USB SDR: $msg" }
        }.also { usbSource = it }
        view.source = src
        refreshSourceHighlights()
        src.open()
    }

    override fun onDestroy() {
        usbSource?.close()
        super.onDestroy()
    }

    // ---- ABOUT tab ------------------------------------------------------------------------------
    private fun buildAbout() {
        content.addView(TextView(this).apply {
            setTextColor(0xFFC7CDD4.toInt()); textSize = 13f; setPadding(0, dp(4), 0, 0)
            text = "AERORUSH FPV\n\n" +
                "Our own analog-FPV viewer. The picture is produced by our clean-room FM/NTSC " +
                "decoder; nothing here is derived from other apps.\n\n" +
                "Signal source: synthetic (built-in NTSC/FM generator) — the app runs and every " +
                "screen is live without an SDR dongle, and it doubles as a decoder self-test.\n\n" +
                "Channel scan and tuning go through a RadioSource interface. The USB SDR backend " +
                "(RTL8812BU) is wired via fd: the chip bring-up and IQ streaming reuse the GPL " +
                "wifi-sdr + devourer stack (attributed), feeding our decoder. Native build is the " +
                "remaining step — see docs/SDR-INTEGRATION.md.\n\n" +
                "License: GPL-2.0-or-later (GPL-2.0-only when linking the SDR stack)."
        })
    }

    // ---- status loop ----------------------------------------------------------------------------
    private fun startStatusLoop() {
        val tick = object : Runnable {
            override fun run() {
                val f = Channels.freq(settings.band, settings.channel)
                status.text = "AERORUSH FPV   ·   ${settings.band}${settings.channel + 1} ${f}MHz   ·   lines ${view.lastGoodLines}   ·   ☰ menu"
                ui.postDelayed(this, 250)
            }
        }
        ui.post(tick)
    }

    // ---- small view helpers ---------------------------------------------------------------------
    private fun title(t: String) = TextView(this).apply {
        text = t; setTextColor(Color.WHITE); textSize = 20f; setTypeface(null, Typeface.BOLD)
    }
    private fun sub(t: String) = TextView(this).apply { text = t; setTextColor(0xFF8A929A.toInt()); textSize = 12f }
    private fun sectionLabel(t: String) = TextView(this).apply {
        text = t; setTextColor(ACCENT); textSize = 11f; isAllCaps = true; setPadding(0, dp(12), 0, dp(4))
    }
}
