package ai.aerorush.fpv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * Full-screen video surface. A background thread pulls IQ from the [RadioSource], runs our decoder,
 * and blits the recovered frame, scaled per the Fit/Fill/Stretch setting.
 */
class DecoderView(ctx: Context) : SurfaceView(ctx), SurfaceHolder.Callback {

    @Volatile var source: RadioSource = SyntheticRadioSource()
    @Volatile var color = true
    @Volatile var fit = 0
    @Volatile var lastGoodLines = 0

    private val w = 640
    private val h = 480
    // ~2 PAL fields at 20 MS/s (one field = 400k complex). The batch decoder needs a whole field per call to
    // find vertical sync; a smaller buffer gives it a fraction of a field and it decodes to noise.
    private val iq = ShortArray(840_000 * 2)
    private val px = IntArray(w * h)
    private val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    @Volatile private var running = false
    private var thread: Thread? = null

    init {
        holder.addCallback(this)
        setBitmapFilter()
    }

    private fun setBitmapFilter() { paint.isFilterBitmap = true }

    override fun surfaceCreated(h: SurfaceHolder) {
        running = true
        thread = Thread { loop() }.also { it.start() }
    }

    override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(h: SurfaceHolder) {
        running = false
        thread?.join(500)
        thread = null
    }

    private fun loop() {
        val fs = source.sampleRate
        while (running) {
            val n = source.readIq(iq)
            lastGoodLines = NativeCore.decode(iq, n, fs, color, px, w, h)
            bmp.setPixels(px, 0, w, 0, 0, w, h)
            val c = holder.lockCanvas() ?: continue
            try {
                c.drawColor(Color.BLACK)
                drawScaled(c)
            } finally {
                holder.unlockCanvasAndPost(c)
            }
        }
    }

    private fun drawScaled(c: Canvas) {
        val vw = c.width.toFloat()
        val vh = c.height.toFloat()
        val m = Matrix()
        when (fit) {
            2 -> m.setScale(vw / w, vh / h)                              // Stretch
            1 -> { val s = maxOf(vw / w, vh / h); m.setScale(s, s); m.postTranslate((vw - w * s) / 2, (vh - h * s) / 2) } // Fill (crop)
            else -> { val s = minOf(vw / w, vh / h); m.setScale(s, s); m.postTranslate((vw - w * s) / 2, (vh - h * s) / 2) } // Fit
        }
        c.drawBitmap(bmp, m, paint)
    }
}
