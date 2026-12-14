// SPDX-License-Identifier: GPL-2.0-or-later
// Writes the H.264 access units that go to the goggles into an MP4 on the phone, so the recording is exactly what the
// goggles show (the goggles can't record in Virtual Flight mode). It muxes the already-encoded stream — no second
// encoder — so it costs almost nothing. Fed only from the bridge loop thread.
package com.fpvdroid.goggles;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import com.fpvdroid.goggles.core.AnnexB;
import java.io.IOException;
import java.nio.ByteBuffer;

final class Mp4Recorder {
    private final MediaMuxer muxer;
    private final int track;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private final long stepUs;          // µs per frame, used when a frame's draw time is unknown
    private boolean started;
    private long baseUs = -1;           // draw time of the first recorded frame (rebase to 0)
    private long lastUs = -1;           // last PTS written (the muxer needs strictly increasing times)
    private long fallbackUs;            // synthesised PTS when no draw time is known

    /** {@code config} is the encoder's SPS+PPS (Annex-B). Throws if it can't be parsed or the file can't be opened. */
    Mp4Recorder(String path, int width, int height, byte[] config, int fps) throws IOException {
        stepUs = fps > 0 ? 1_000_000L / fps : 33_333L;
        byte[] sps = null, pps = null;
        if (config != null) {
            for (byte[] nal : AnnexB.split(config)) {
                int t = nal.length > 4 ? (nal[4] & 0x1f) : -1;   // skip the 4-byte start code
                if (t == AnnexB.NAL_SPS) sps = nal;
                else if (t == AnnexB.NAL_PPS) pps = nal;
            }
        }
        if (sps == null || pps == null) throw new IOException("no SPS/PPS for the recording");
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
        f.setByteBuffer("csd-0", ByteBuffer.wrap(sps));
        f.setByteBuffer("csd-1", ByteBuffer.wrap(pps));
        muxer = new MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        track = muxer.addTrack(f);
        muxer.start();
        started = true;
    }

    /** One access unit already sent to the goggles. {@code drawnUs} < 0 if unknown. */
    void write(byte[] au, boolean keyframe, long drawnUs) {
        if (!started) return;
        if (baseUs < 0) {
            if (!keyframe) return;                       // an MP4 must begin on a keyframe
            baseUs = drawnUs >= 0 ? drawnUs : 0;
        }
        long pts = drawnUs >= 0 ? drawnUs - baseUs : (fallbackUs += stepUs);
        if (pts <= lastUs) pts = lastUs + 1;             // strictly increasing
        lastUs = pts;
        info.set(0, au.length, pts, keyframe ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
        try {
            muxer.writeSampleData(track, ByteBuffer.wrap(au), info);
        } catch (IllegalStateException ignored) {        // muxer stopped under us
        }
    }

    /** Finalise the file. Safe to call once. */
    void close() {
        if (!started) return;
        started = false;
        try { muxer.stop(); } catch (RuntimeException ignored) { }
        muxer.release();
    }
}
