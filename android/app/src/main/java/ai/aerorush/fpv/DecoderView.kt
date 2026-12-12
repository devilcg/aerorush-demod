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
    private val iq = ShortArray(265_000 * 2)
    private val px = IntArray(w * h)
    private val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    // Push-frame path (fpvDROID radio engine): bitmap sized to the engine's frame, allocated lazily.
    private var framePx = IntArray(0)
    private var frameBmp: Bitmap? = null
    private var frameW = 0
    private var frameH = 0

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
        while (running) {
            val src = source
            if (src.providesFrames) { drawPushFrame(src); continue }

            val n = src.readIq(iq)
            lastGoodLines = NativeCore.decode(iq, n, source.sampleRate, color, px, w, h)
            bmp.setPixels(px, 0, w, 0, 0, w, h)
            val c = holder.lockCanvas() ?: continue
            try {
                c.drawColor(Color.BLACK)
                drawScaled(c, bmp, w, h)
            } finally {
                holder.unlockCanvasAndPost(c)
            }
        }
    }

    /** Pull the latest finished frame from a push source (radio engine) and blit it. */
    private fun drawPushFrame(src: RadioSource) {
        val fw = src.frameW; val fh = src.frameH
        if (fw <= 0 || fh <= 0) { Thread.sleep(16); return }        // no lock yet — idle until a frame arrives
        if (fw != frameW || fh != frameH || frameBmp == null) {
            frameW = fw; frameH = fh
            framePx = IntArray(fw * fh)
            frameBmp = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888)
        }
        if (!src.readFrame(framePx)) { Thread.sleep(4); return }     // no new frame since last poll
        val fb = frameBmp ?: return
        fb.setPixels(framePx, 0, fw, 0, 0, fw, fh)
        lastGoodLines = fh
        val c = holder.lockCanvas() ?: return
        try {
            c.drawColor(Color.BLACK)
            drawScaled(c, fb, fw, fh)
        } finally {
            holder.unlockCanvasAndPost(c)
        }
    }

    private fun drawScaled(c: Canvas, b: Bitmap, bw: Int, bh: Int) {
        val vw = c.width.toFloat()
        val vh = c.height.toFloat()
        val m = Matrix()
        when (fit) {
            2 -> m.setScale(vw / bw, vh / bh)                              // Stretch
            1 -> { val s = maxOf(vw / bw, vh / bh); m.setScale(s, s); m.postTranslate((vw - bw * s) / 2, (vh - bh * s) / 2) } // Fill (crop)
            else -> { val s = minOf(vw / bw, vh / bh); m.setScale(s, s); m.postTranslate((vw - bw * s) / 2, (vh - bh * s) / 2) } // Fit
        }
        c.drawBitmap(b, m, paint)
    }
}
