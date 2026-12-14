// SPDX-License-Identifier: GPL-2.0-or-later
// A camera-style record control drawn over the picture: a translucent ring with a red dot (idle) that becomes a red
// rounded square with a blinking dot and elapsed time while recording. Tapping toggles; the owner performs the
// actual start/stop and calls setRecording() with the result, so the look always follows the real state.
package com.fpvdroid.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

class RecordButton(ctx: Context) : View(ctx) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(3f) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = RED }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = dp(13f); textAlign = Paint.Align.CENTER; typeface = Skin.MEDIUM
    }

    private var recording = false
    private var startMs = 0L
    private val tick = object : Runnable {
        override fun run() { if (recording) { invalidate(); postDelayed(this, 500) } }
    }

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Record"
    }

    /** Idempotent: no redraw if the state is unchanged, so the owner can call it from a periodic refresh. */
    fun setRecording(on: Boolean) {
        if (on == recording) return
        recording = on
        if (on) { startMs = System.currentTimeMillis(); removeCallbacks(tick); post(tick) } else removeCallbacks(tick)
        invalidate()
    }

    fun isRecording() = recording

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - dp(5f)
        ring.color = if (recording) RED else 0xCCFFFFFF.toInt()
        c.drawCircle(cx, cy, r, ring)
        if (recording) {
            val s = r * 0.5f                                   // red rounded square = stop
            c.drawRoundRect(RectF(cx - s, cy - s, cx + s, cy + s), dp(4f), dp(4f), fill)
            val secs = ((System.currentTimeMillis() - startMs) / 1000).toInt()
            val blink = (System.currentTimeMillis() / 500) % 2 == 0L
            val text = (if (blink) "● " else "  ") + "%d:%02d".format(secs / 60, secs % 60)
            c.drawText(text, cx, cy - r - dp(8f), label)
        } else {
            c.drawCircle(cx, cy, r * 0.62f, fill)             // red dot = record
        }
    }

    private companion object {
        const val RED = 0xFFE23B3B.toInt()
    }
}
