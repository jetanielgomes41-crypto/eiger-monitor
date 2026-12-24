package com.eigervisuals.monitor;
import android.media.*;
import android.os.*;
import android.view.Surface;
import java.nio.ByteBuffer;
import java.util.*;
/** Records what the phone receives into an MP4: the picture through a surface, the sound as samples. One object is one take. */
final class Rec {
    interface Out { void done(String error); }
    private final MediaCodec v; private volatile MediaCodec a; private final MediaMuxer mux; final Surface surface; final int w, h; private final Runnable close; private final long t0 = System.nanoTime();
    private int tv = -1, ta = -1; private boolean started, ended; private volatile boolean stop; private MediaFormat fv, fa; private final List<Object[]> early = new ArrayList<>(); private long lastV = -1, lastA = -1, samples = -1, bytes; private int rate, ch; private Thread th; private volatile String err; private final boolean mic; private boolean wantA; volatile String note = "";
    /** close runs after the file is finished */
    Rec(MediaMuxer m, int w, int h, int fps, boolean sound, Runnable close) throws Exception {
        mux = m; this.w = w; this.h = h; this.close = close; wantA = mic = sound;
        MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h); f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); f.setInteger(MediaFormat.KEY_BIT_RATE, rate(w, h, fps)); f.setInteger(MediaFormat.KEY_FRAME_RATE, Math.max(15, Math.min(60, fps))); f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        f.setInteger("color-standard", 1); f.setInteger("color-range", 2); f.setInteger("color-transfer", 3);      // Rec.709, video range
        MediaCodec c = MediaCodec.createEncoderByType("video/avc"); try { c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); surface = c.createInputSurface(); c.start(); } catch (Exception e) { c.release(); throw e; }
        v = c; th = new Thread(this::run, "recorder"); th.start();
    }
    static int rate(int w, int h, int fps) { return (int) Math.max(8e6, Math.min(60e6, w * (double) h * Math.max(24, Math.min(60, fps)) * .45)); }
    long now() { return System.nanoTime() - t0; }
    String error() { return err; }
    /** false when a take that should have sound has none */
    boolean heard() { return !mic || lastA >= 0; }
    double mb() { return bytes / 1e6; }

    private void run() {
        MediaCodec.BufferInfo b = new MediaCodec.BufferInfo(); long until = 0; boolean eos = false;
        try { while (true) {
            if (stop && !eos) { eos = true; v.signalEndOfInputStream(); until = SystemClock.uptimeMillis() + 3000; }
            int i = v.dequeueOutputBuffer(b, 10000); if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) synchronized (this) { fv = v.getOutputFormat(); begin(); }
            else if (i >= 0) { if (b.size > 0 && (b.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) { b.presentationTimeUs = lastV = Math.max(lastV + 1, b.presentationTimeUs); put(true, v.getOutputBuffer(i), b); } v.releaseOutputBuffer(i, false); if ((b.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break; }
            if (eos && SystemClock.uptimeMillis() > until) break;
            synchronized (this) { if (!started && wantA && now() > 12000000000L && fv != null) { wantA = false; begin(); } }      // the sound never came, the picture goes on
        } } catch (Exception e) { err = String.valueOf(e); }
    }
    private void begin() { if (started || fv == null || (wantA && fa == null)) return; tv = mux.addTrack(fv); if (fa != null) ta = mux.addTrack(fa); mux.start(); started = true; for (Object[] x : early) write((Boolean) x[0], (ByteBuffer) x[1], (MediaCodec.BufferInfo) x[2]); early.clear(); }
    private synchronized void put(boolean video, ByteBuffer d, MediaCodec.BufferInfo b) { if (ended) return; if (started) { write(video, d, b); return; } ByteBuffer c = ByteBuffer.allocateDirect(b.size); d.position(b.offset).limit(b.offset + b.size); c.put(d); c.flip(); MediaCodec.BufferInfo n = new MediaCodec.BufferInfo(); n.set(0, b.size, b.presentationTimeUs, b.flags); early.add(new Object[]{video, c, n}); }
    private void write(boolean video, ByteBuffer d, MediaCodec.BufferInfo b) { int t = video ? tv : ta; if (t < 0) return; mux.writeSampleData(t, d, b); bytes += b.size; }

    /** sound from the listening thread, always the same thread */
    void pcm(short[] s, int n, int rate, int ch) {
        if (stop || err != null) return; try {
            if (a == null) { if (!wantA) return; this.rate = rate; this.ch = ch; MediaFormat f = MediaFormat.createAudioFormat("audio/mp4a-latm", rate, ch); f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); f.setInteger(MediaFormat.KEY_BIT_RATE, 192000); f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536); a = MediaCodec.createEncoderByType("audio/mp4a-latm"); a.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); a.start(); }
            if (samples < 0) samples = Math.max(0, now() / 1000 * rate / 1000000 - n / ch);
            int i = a.dequeueInputBuffer(20000); if (i >= 0) { ByteBuffer b = a.getInputBuffer(i); b.clear(); int k = Math.min(n, b.capacity() / 2); b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(s, 0, k); a.queueInputBuffer(i, 0, k * 2, samples * 1000000L / rate, 0); }
            samples += n / ch; drainA(0);
        } catch (Exception e) { note = "sound in the movie: " + e; synchronized (this) { wantA = false; try { begin(); } catch (Exception x) { err = String.valueOf(x); } } }
    }
    private void drainA(long wait) { MediaCodec.BufferInfo b = new MediaCodec.BufferInfo(); while (true) { int i = a.dequeueOutputBuffer(b, wait); if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) synchronized (this) { fa = a.getOutputFormat(); begin(); } else if (i >= 0) { if (b.size > 0 && (b.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) { b.presentationTimeUs = lastA = Math.max(lastA + 1, b.presentationTimeUs); put(false, a.getOutputBuffer(i), b); } a.releaseOutputBuffer(i, false); } else if (i == MediaCodec.INFO_TRY_AGAIN_LATER) return; } }

    /** Call after the engine has let go of the surface and the sound has stopped. */
    void finish(Out o) {
        stop = true; if (a != null) try { drainA(fa == null ? 300000 : 10000); } catch (Exception ignored) { } try { th.join(4000); } catch (InterruptedException ignored) { }
        synchronized (this) { try { if (!started) { wantA = false; begin(); } } catch (Exception e) { if (err == null) err = String.valueOf(e); } ended = true; try { if (started) mux.stop(); else if (err == null) err = "empty"; } catch (Exception e) { err = String.valueOf(e); } try { mux.release(); } catch (Exception ignored) { } }
        try { v.stop(); } catch (Exception ignored) { } v.release(); surface.release(); if (a != null) { try { a.stop(); } catch (Exception ignored) { } a.release(); } if (bytes == 0 && err == null) err = "empty"; close.run(); o.done(err);
    }
}
