package com.eigervisuals.monitor;
import android.content.Context;
import android.graphics.*;
import android.opengl.*;
import android.os.*;
import android.view.Surface;
import java.io.*;
import java.nio.*;
import java.util.*;
/** Draws the picture and the tools. One thread owns everything here. Always shows the newest frame and never queues old ones. */
final class Engine implements Uvc.Cb {
    interface Out { void auto(int kind); void turned(int quarter); void shape(boolean vertical); void started(Formats.F f); void failed(String why); void slid(int kind, String text, float at, String error); }
    private final Context ctx; private final Out out; private final HandlerThread th; final Handler h;
    private EGLDisplay dpy; private EGLContext egl; private EGLConfig cfg; private EGLSurface pb;
    private final EGLSurface[] win = new EGLSurface[3]; private final int[] ww = new int[3], wh = new int[3];       // the phone, the client screen, the recorder
    private int pEdge, pMark, edT, edF, mkT, mkF, smT, smF, ew, eh; private final Peaks peaks = new Peaks(); private final ByteBuffer pkBuf = ByteBuffer.allocateDirect(Peaks.W * Peaks.H * 4); private final byte[] pkB = new byte[Peaks.W * Peaks.H * 4]; private boolean pkReady; private int pkN;
    private int pIn, pView, pStat, pSample, pWave, pCopy, vbo, vao, vaoW, texA, texB, logT, logF, stT0, stF0, lutT, emptyLut, lutN;
    private final Map<Integer, Map<String, Integer>> loc = new HashMap<>();
    private int W = 1920, H = 1080; private volatile boolean haveFrame;
    private int fmt = -1, tw, thh; private boolean full; private String range = "auto"; private int fullHits, seen;
    private long uvc; private ByteBuffer[] bufs; private List<Formats.F> tries; private Formats.F now; private byte[] jpg; private Bitmap bmp;
    private boolean sample; private final int[] sTex = new int[5]; float foc = 2.6f, exp = .6f;
    final AutoSense sense = new AutoSense(); final TurnSense turns = new TurnSense(); private boolean pillar; volatile int sampleTurn; private final ByteBuffer stats = ByteBuffer.allocateDirect(160 * 90 * 4); private final byte[] stB = new byte[160 * 90 * 4]; private long lastStat; private boolean statReady;
    private float a = 2, b = 2, p = 0, d = 1, fc = 0, pk = 0, zx = .5f, zy = .5f; private int curve = 0; private float[] gam = GAM[0]; volatile boolean senseOn;
    /** where the picture sits on the phone (parts of the window), how it is turned, what part of it is shown there and on stills and the client screen */
    private float rx = 0, ry = 0, rw = 1, rh = 1, still = 16 / 9f; private boolean tall; private float[] m = {1, 0, 0, 1}, mc = {1, 0, 0, 1};
    private int frames; private long t0; volatile float fps; volatile String gpu = "", err = "";
    /** camera gamut to Rec.709, column by column */
    static final float[][] GAM = {
        {2.11985f, -.23034f, -.01423f, -1.07571f, 1.37244f, -.15022f, -.04415f, -.14211f, 1.16445f},   // F-Gamut C
        {1.66049f, -.12455f, -.01815f, -.58764f, 1.13290f, -.10058f, -.07285f, -.00835f, 1.11873f},    // Rec.2020: F-Gamut, N-Gamut
        {1.62695f, -.17852f, -.04444f, -.54014f, 1.41794f, -.19592f, -.08681f, -.23943f, 1.24036f},    // S-Gamut3.Cine
        {1.92386f, -.20431f, -.02369f, -.79876f, 1.49590f, -.42013f, -.12510f, -.29159f, 1.44381f},    // Cinema Gamut
        {1.80658f, -.17009f, -.02521f, -.69570f, 1.30596f, -.15447f, -.11088f, -.13586f, 1.17967f},    // V-Gamut
        {1, 0, 0, 0, 1, 0, 0, 0, 1}};

    Engine(Context c, Out o) { ctx = c; out = o; th = new HandlerThread("picture", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY); th.start(); h = new Handler(th.getLooper()); post(this::init); }
    private void post(Runnable r) { h.post(() -> { try { r.run(); } catch (Throwable t) { err = String.valueOf(t); android.util.Log.e("Eiger", "engine", t); } }); }

    /* ---------- set-up ---------- */
    private void init() {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); int[] v = new int[2]; EGL14.eglInitialize(dpy, v, 0, v, 1);
        int[] at = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
        EGLConfig[] c = new EGLConfig[1]; int[] ar = Arrays.copyOf(at, at.length + 2); ar[at.length - 1] = 0x3142; ar[at.length] = 1; ar[at.length + 1] = EGL14.EGL_NONE;      // a surface that can also be recorded
        if (!EGL14.eglChooseConfig(dpy, ar, 0, c, 0, 1, v, 0) || v[0] < 1) EGL14.eglChooseConfig(dpy, at, 0, c, 0, 1, v, 0); cfg = c[0];
        egl = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        pb = EGL14.eglCreatePbufferSurface(dpy, cfg, new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0); EGL14.eglMakeCurrent(dpy, pb, pb, egl);
        gpu = GLES20.glGetString(GLES20.GL_RENDERER);
        pIn = prog("fbo.vert", "in.frag"); pSample = prog("fbo.vert", "sample.frag"); pStat = prog("fbo.vert", "stat.frag"); pView = prog("quad.vert", "view.frag"); pWave = prog("wave.vert", "wave.frag"); pCopy = prog("quad.vert", "copy.frag"); pEdge = prog("fbo.vert", "edge.frag"); pMark = prog("fbo.vert", "mark.frag");
        int[] x = new int[1]; GLES20.glGenBuffers(1, x, 0); vbo = x[0]; FloatBuffer f = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer(); f.put(new float[]{-1, -1, 3, -1, -1, 3}).flip();
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 24, f, GLES20.GL_STATIC_DRAW);
        GLES30.glGenVertexArrays(1, x, 0); vao = x[0]; GLES30.glBindVertexArray(vao); GLES20.glEnableVertexAttribArray(0); GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0);
        GLES30.glGenVertexArrays(1, x, 0); vaoW = x[0]; GLES30.glBindVertexArray(vao); GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        texA = tex(false); texB = tex(false); logT = tex(true); edT = tex(false); mkT = tex(true); smT = tex(false); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, Peaks.W, Peaks.H, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null); smF = fbo(smT); size(1920, 1080); stT0 = tex(false); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 160, 90, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null); stF0 = fbo(stT0);
        GLES20.glGenTextures(1, x, 0); emptyLut = x[0]; GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, emptyLut); lutPar(); GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB8, 1, 1, 1, 0, GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(4)); lutT = emptyLut;
    }
    private void lutPar() { for (int k : new int[]{GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T, GLES30.GL_TEXTURE_WRAP_R}) GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, k, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR); }
    private static int tex(boolean lin) { int[] x = new int[1]; GLES20.glGenTextures(1, x, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, x[0]); int f = lin ? GLES20.GL_LINEAR : GLES20.GL_NEAREST; GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, f); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, f); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE); return x[0]; }
    private static int fbo(int t) { int[] x = new int[1]; GLES20.glGenFramebuffers(1, x, 0); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, x[0]); GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t, 0); return x[0]; }
    private void size(int w, int hh) { W = w; H = hh; GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, logT); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, hh, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null); if (logF == 0) logF = fbo(logT); haveFrame = false;
        ew = Math.min(w, 1280); eh = Math.max(1, Math.round(hh * (float) ew / w)); for (int t : new int[]{edT, mkT}) { GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, ew, eh, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null); } if (edF == 0) { edF = fbo(edT); mkF = fbo(mkT); } peaks.reset(); pkReady = false; pkN = 0; }
    /** Finds the sharp edges. While nobody looks at them only now and then, so that the noise is known when they are needed. */
    private boolean fresh; private int kind() { return sharp > 2.5f ? 0 : sharp > 1.5f ? 1 : 2; }
    private void peak(boolean must) {
        if (!haveFrame || fresh || (!must && pkN++ % 10 != 0)) return; fresh = true; GLES30.glBindVertexArray(vao); GLES20.glDisable(GLES20.GL_BLEND);
        if (pkReady) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, smF); pkBuf.position(0); GLES20.glReadPixels(0, 0, Peaks.W, Peaks.H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pkBuf); pkBuf.position(0); pkBuf.get(pkB); peaks.push(pkB, Peaks.W * Peaks.H); }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, edF); GLES20.glViewport(0, 0, ew, eh); GLES20.glUseProgram(pEdge); bind(0, logT); GLES20.glUniform1i(u(pEdge, "T"), 0); GLES20.glUniform2f(u(pEdge, "px"), 1f / ew, 1f / eh); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
        float[] n = peaks.noise; GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, mkF); GLES20.glUseProgram(pMark); bind(0, edT); bind(1, logT); GLES20.glUniform1i(u(pMark, "E"), 0); GLES20.glUniform1i(u(pMark, "T"), 1); GLES20.glUniform2f(u(pMark, "px"), 1f / ew, 1f / eh); GLES20.glUniform4f(u(pMark, "n0"), n[0], n[1], n[2], n[3]); GLES20.glUniform4f(u(pMark, "n1"), n[4], n[5], n[6], n[7]); GLES20.glUniform1f(u(pMark, "th"), peaks.limit(kind())); GLES20.glUniform1f(u(pMark, "k"), peaks.above(kind())); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, mkF); GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, smF); GLES30.glBlitFramebuffer(0, 0, ew, eh, 0, 0, Peaks.W, Peaks.H, GLES20.GL_COLOR_BUFFER_BIT, GLES20.GL_NEAREST); pkReady = true;
    }
    private boolean marks() { return Math.abs(a - 3) < .5f || Math.abs(b - 3) < .5f && p > 0 || pk > 0; }
    private String asset(String n) { try (InputStream i = ctx.getAssets().open("shaders/" + n)) { return new String(Shoots.all(i, 1 << 20), "UTF-8"); } catch (IOException e) { throw new RuntimeException(e); } }
    private int prog(String v, String f) {
        int p = GLES20.glCreateProgram(); int[] k = {GLES20.GL_VERTEX_SHADER, GLES20.GL_FRAGMENT_SHADER}; String[] s = {v, f}; int[] ok = new int[1];
        for (int i = 0; i < 2; i++) { int o = GLES20.glCreateShader(k[i]); GLES20.glShaderSource(o, asset(s[i])); GLES20.glCompileShader(o); GLES20.glGetShaderiv(o, GLES20.GL_COMPILE_STATUS, ok, 0); if (ok[0] == 0) throw new RuntimeException(s[i] + ": " + GLES20.glGetShaderInfoLog(o)); GLES20.glAttachShader(p, o); }
        GLES20.glBindAttribLocation(p, 0, "v"); GLES20.glLinkProgram(p); GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0); if (ok[0] == 0) throw new RuntimeException(f + ": " + GLES20.glGetProgramInfoLog(p));
        loc.put(p, new HashMap<>()); return p;
    }
    private int u(int p, String n) { Map<String, Integer> m = loc.get(p); Integer i = m.get(n); if (i == null) m.put(n, i = GLES20.glGetUniformLocation(p, n)); return i; }
    private static void bind(int unit, int t) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t); }

    /* ---------- what the rest of the app asks for ---------- */
    void surface(int i, Surface s, int w, int hh) { post(() -> { drop(i); if (s != null && s.isValid()) { win[i] = EGL14.eglCreateWindowSurface(dpy, cfg, s, new int[]{EGL14.EGL_NONE}, 0); ww[i] = w; wh[i] = hh; EGL14.eglMakeCurrent(dpy, win[i], win[i], egl); EGL14.eglSwapInterval(dpy, 0); } draw(); }); }
    /** returns only when the surface is no longer used, as Android demands */
    void gone(int i) { final Object l = new Object(); final boolean[] done = {false}; h.post(() -> { try { drop(i); } finally { synchronized (l) { done[0] = true; l.notifyAll(); } } }); synchronized (l) { long end = SystemClock.uptimeMillis() + 1000; while (!done[0] && SystemClock.uptimeMillis() < end) try { l.wait(100); } catch (InterruptedException e) { return; } } }
    private void drop(int i) { if (win[i] != null) { EGL14.eglMakeCurrent(dpy, pb, pb, egl); EGL14.eglDestroySurface(dpy, win[i]); win[i] = null; } }
    private volatile float zm = 1, sharp = 2;
    void view(float a, float b, float p, float d, float fc, float pk, float zx, float zy, float zm, float sharp) { h.removeCallbacks(redraw); boolean fade = this.a == a && this.b == b && this.p == p && this.zx == zx && this.zy == zy && this.zm == zm; this.zm = zm; if (this.sharp != sharp) fresh = false; this.sharp = sharp; this.a = a; this.b = b; this.p = p; this.d = d; this.fc = fc; this.pk = pk; this.zx = zx; this.zy = zy; if (!fade || SystemClock.uptimeMillis() - lastFrame > 90) h.post(redraw); }      // a tool that fades in is drawn with the next picture, which is already on its way
    private final Runnable redraw = () -> { try { draw(); } catch (Throwable t) { err = String.valueOf(t); } };
    static float[] map(int turn, float cw, float ch) { switch (turn & 3) { case 1: return new float[]{0, ch, -cw, 0}; case 2: return new float[]{-cw, 0, 0, -ch}; case 3: return new float[]{0, -ch, cw, 0}; default: return new float[]{cw, 0, 0, ch}; } }
    void frame(float x, float y, float w, float hh, boolean tall, int turn, float cw, float ch, float fw, float fh, float aspect) { post(() -> { rx = x; ry = y; rw = w; rh = hh; this.tall = tall; turnNow = turn & 3; m = map(turn, cw, ch); mc = map(turn, fw, fh); still = aspect; draw(); }); }
    private int turnNow; private Rec rec; private float[] mr;
    /** size of a recording: the full picture, upright */
    int[] recSize() { int w = W & ~1, hh = H & ~1; return turnNow % 2 == 1 ? new int[]{hh, w} : new int[]{w, hh}; }
    boolean picture() { return haveFrame; }
    int rate() { Formats.F f = now; return f != null ? f.fps : 30; }
    void recTo(Rec r) { final java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1); h.post(() -> { try { rec = null; drop(2); if (r != null) { win[2] = EGL14.eglCreateWindowSurface(dpy, cfg, r.surface, new int[]{EGL14.EGL_NONE}, 0); ww[2] = r.w; wh[2] = r.h; int t = turnNow; if ((t % 2 == 1) != (r.h > r.w)) t = r.h > r.w ? 1 : 0; mr = map(t, 1, 1); rec = r; } } catch (Throwable t) { err = String.valueOf(t); } finally { l.countDown(); } }); try { l.await(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { } }
    private void film() { Rec r = rec; if (r == null || win[2] == null) return; if (!EGL14.eglMakeCurrent(dpy, win[2], win[2], egl)) { drop(2); return; } GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES30.glBindVertexArray(vao); GLES20.glDisable(GLES20.GL_BLEND); float as = mr[0] == 0 ? (float) H / W : (float) W / H; int fw = Math.min(r.w, Math.round(r.h * as)), fh = Math.min(r.h, Math.round(r.w / as)); if (r.w - fw < 4 && r.h - fh < 4) GLES20.glViewport(0, 0, r.w, r.h); else { GLES20.glViewport(0, 0, r.w, r.h); GLES20.glClearColor(0, 0, 0, 1); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); GLES20.glViewport((r.w - fw) / 2, (r.h - fh) / 2, fw, fh); }      /* the camera changed to another shape during the take */ GLES20.glUseProgram(pCopy); bind(0, logT); GLES20.glUniform1i(u(pCopy, "T"), 0); GLES20.glUniform4fv(u(pCopy, "M"), 1, mr, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3); EGLExt.eglPresentationTimeANDROID(dpy, win[2], r.now()); EGL14.eglSwapBuffers(dpy, win[2]); }
    /** a touch on the shown picture (0..1) as a place in the camera's own picture */
    float[] at(float x, float y, boolean punched) { if (punched) { x = Math.max(.2f, Math.min(.8f, zx)) + (x - .5f) / 2.5f; y = Math.max(.2f, Math.min(.8f, zy)) + (y - .5f) / 2.5f; } float[] k = m; x -= .5f; y -= .5f; float a = .5f + k[0] * x + k[1] * y, b = .5f + k[2] * x + k[3] * y; return new float[]{clamp(a), clamp(b)}; }
    private static float clamp(float v) { return Math.max(0, Math.min(1, v)); }
    /** what the camera itself says it can do over a video connection, and moving its focus where it can */
    private long[] ctl; private long ctlLast;
    /** the same by the video connection, for cameras that offer it there: bit 5 is the lens, bit 3 the shutter time */
    boolean canSlide(int kind) { return (camCan & (kind == 0 ? 1L << 5 : 1L << 3)) != 0; }
    void slide(int kind, double v, int phase) { h.post(() -> { if (uvc == 0) return; if (phase == 0) { ctl = Uvc.ctl(uvc, kind); ctlLast = ctl[0]; if (ctl[2] <= ctl[1]) { err = "slide " + ctl[2]; ctl = null; out.slid(kind, "", -1, "The camera did not accept that."); return; } if (Uvc.setCtl(uvc, kind, ctl[0], true) < 0) err = "slide manual"; } if (ctl == null) return;
        long t = kind == 0 ? ctl[0] + Math.round(v * (ctl[2] - ctl[1]) * .6) : Math.round(Math.max(1, ctl[0]) * Math.pow(2, v / 3)); t = Math.max(ctl[1], Math.min(ctl[2], t)); if (t == ctlLast) return; ctlLast = t; int r = Uvc.setCtl(uvc, kind, t, false); if (r < 0) { err = "slide " + r; ctl = null; out.slid(kind, "", -1, "The camera did not accept that."); return; }
        out.slid(kind, kind == 0 ? "" : "1/" + Math.max(1, Math.round(10000.0 / t)), (float) (kind == 0 ? (t - ctl[1]) / (double) (ctl[2] - ctl[1]) : Math.log((double) t / Math.max(1, ctl[1])) / Math.log((double) ctl[2] / Math.max(1, ctl[1]))), ""); }); }
    volatile long camCan; void focus(float x, float y) { h.post(() -> { if (uvc != 0 && (camCan & 1L << 21) != 0) { int r = Uvc.region(uvc, x, y); if (r < 0) err = "focus " + r; } }); }

    /* ---------- pictures that arrive one by one, from a Fujifilm camera in tether mode ---------- */
    private final java.util.concurrent.atomic.AtomicReference<byte[]> single = new java.util.concurrent.atomic.AtomicReference<>(); private volatile boolean direct;
    void direct(boolean on) { direct = on; single.set(null); post(() -> { if (on) { sample = false; h.removeCallbacks(tick); haveFrame = false; now = null; fps = 0; frames = 0; sense.reset(); turns.reset(); } else if (uvc == 0 && !sample) { haveFrame = false; now = null; draw(); } }); }
    void jpeg(byte[] b) { if (direct && single.getAndSet(b) == null) h.post(oneFrame); }
    private final Runnable oneFrame = () -> { try { one(); } catch (Throwable t) { err = String.valueOf(t); } };
    private void one() { byte[] b = single.getAndSet(null); if (b == null || !direct || uvc != 0) return; if (!jpeg(b, b.length, true)) return; boolean first = !haveFrame; toLog(); if (first) out.started(now); frameDone(); }
    /** Decodes into the first texture. The picture keeps the shape the camera sends: 3:2 is the whole sensor. */
    private boolean jpeg(byte[] d, int len, boolean own) {
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inMutable = true; o.inBitmap = bmp; Bitmap m; try { m = BitmapFactory.decodeByteArray(d, 0, len, o); } catch (IllegalArgumentException e) { bmp = null; o.inBitmap = null; m = BitmapFactory.decodeByteArray(d, 0, len, o); }
        if (m == null) return false; bmp = m; int w = m.getWidth(), hh = m.getHeight();
        if (own && (now == null || W != w || H != hh)) { size(w, hh); now = new Formats.F("USB", 2, w, hh, 30); }
        bind(0, texA); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, m, 0); fmt = 2; full = !"limited".equals(range); GLES20.glUseProgram(pIn); GLES20.glUniform1i(u(pIn, "T"), 0); GLES20.glUniform1i(u(pIn, "U"), 1); GLES20.glUniform1f(u(pIn, "W"), W); GLES20.glUniform1i(u(pIn, "curve"), realCurve); GLES20.glUniform1i(u(pIn, "fmt"), fmt); GLES20.glUniform1f(u(pIn, "full"), full ? 1 : 0); return true;
    }
    /** width by height of what the camera sends */
    float shape() { return (float) W / H; }
    void curve(String k, String r) { post(() -> { range = r == null ? "auto" : r; full = "full".equals(range) || ("auto".equals(range) && full); fullHits = seen = 0; int[] m; switch (k == null ? "" : k) { case "flog2": m = new int[]{0, 1}; break; case "flog": m = new int[]{1, 1}; break; case "slog3": m = new int[]{2, 2}; break; case "clog3": m = new int[]{3, 3}; break; case "vlog": m = new int[]{4, 4}; break; case "nlog": m = new int[]{5, 1}; break; case "rec709": m = new int[]{6, 5}; break; default: m = new int[]{0, 0}; } realCurve = m[0]; realGam = GAM[m[1]]; sense.reset(); turns.reset(); draw(); }); }
    private int realCurve; private float[] realGam = GAM[0];
    void lut(Cube c) { post(() -> { if (lutT != emptyLut) GLES20.glDeleteTextures(1, new int[]{lutT}, 0); lutT = emptyLut; lutN = 0; if (c != null) { int[] x = new int[1]; GLES20.glGenTextures(1, x, 0); lutT = x[0]; GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutT); lutPar(); GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB16F, c.n, c.n, c.n, 0, GLES20.GL_RGB, GLES30.GL_HALF_FLOAT, c.rgb); lutN = c.n; } draw(); }); }

    /* ---------- practice picture ---------- */
    void practice(boolean on) { post(() -> { if (on && uvc == 0) { if (sTex[0] == 0) for (int i = 0; i < 5; i++) { try (InputStream in = ctx.getAssets().open("sample/f" + i + ".jpg")) { Bitmap m = BitmapFactory.decodeStream(in); sTex[i] = tex(true); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, m, 0); m.recycle(); } catch (IOException e) { throw new RuntimeException(e); } }
        size(1280, 720); sense.reset(); turns.reset(); sample = true; fps = 0; frames = 0; h.removeCallbacks(tick); h.post(tick); } else { sample = false; h.removeCallbacks(tick); haveFrame = uvc != 0 && haveFrame; draw(); } }); }
    /** for testing: the practice picture in another shape */
    void sampleSize(int w, int hh) { post(() -> { if (sample) size(w, hh); }); }
    void sampleSet(float f, float e) { foc = f; exp = e; }
    private final Runnable tick = new Runnable() { public void run() { if (!sample) return; h.postDelayed(this, 33); try { float f = Math.max(0, Math.min(3.999f, foc)); int i = (int) f; GLES20.glUseProgram(pSample); bind(0, sTex[i]); bind(1, sTex[i + 1]); GLES20.glUniform1i(u(pSample, "A"), 0); GLES20.glUniform1i(u(pSample, "B"), 1); GLES20.glUniform1f(u(pSample, "m"), f - i); GLES20.glUniform1f(u(pSample, "r"), sampleTurn); GLES20.glUniform1f(u(pSample, "g"), (float) Math.pow(2, exp)); toLog(); frameDone(); } catch (Throwable t) { err = String.valueOf(t); } } };
    private void toLog() { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, logF); GLES20.glViewport(0, 0, W, H); GLES30.glBindVertexArray(vao); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3); haveFrame = true; fresh = false; }

    /* ---------- the capture adapter ---------- */
    void open(int fd) { post(() -> { if (uvc != 0) return; sample = false; h.removeCallbacks(tick); long x = Uvc.open(fd, this); if (x <= 0 && x > -200) { out.failed("open " + x); return; } uvc = x; camCan = Uvc.can(uvc); String s = Uvc.formats(uvc); allFormats = s; tries = Formats.ranked(s); next(); }); }
    volatile String allFormats = "";
    private void next() {
        while (tries != null && !tries.isEmpty()) { Formats.F f = tries.remove(0); int cap = Math.max(f.w * f.h * 2, 4 << 20); bufs = new ByteBuffer[3]; for (int i = 0; i < 3; i++) bufs[i] = ByteBuffer.allocateDirect(cap).order(ByteOrder.nativeOrder()); int r = Uvc.start(uvc, f.code, f.w, f.h, f.fps, bufs);
            if (r == 0) { now = f; fmt = -1; frames = 0; full = "full".equals(range); fullHits = seen = 0; size(f.w, f.h); sense.reset(); turns.reset(); long id = uvc; h.postDelayed(() -> { if (uvc == id && now == f && !haveFrame) { Uvc.stop(uvc); next(); } }, 3000); return; } }
        out.failed("no format");
    }
    void close() { post(() -> { if (uvc != 0) { long x = uvc; uvc = 0; now = null; Uvc.close(x); haveFrame = false; fps = 0; draw(); } }); }
    @Override public void onFrame() { h.removeCallbacks(newFrame); h.postAtFrontOfQueue(newFrame); }
    private final Runnable newFrame = () -> { try { grab(); } catch (Throwable t) { err = String.valueOf(t); } };
    private void grab() {
        if (uvc == 0 || now == null) return; long r = Uvc.take(uvc); if (r < 0) return; ByteBuffer d = bufs[(int) (r & 3)]; int len = (int) (r >> 2); d.position(0); boolean first = !haveFrame;
        GLES20.glUseProgram(pIn); GLES20.glUniform1i(u(pIn, "T"), 0); GLES20.glUniform1i(u(pIn, "U"), 1); GLES20.glUniform1f(u(pIn, "W"), W); GLES20.glUniform1i(u(pIn, "curve"), realCurve);
        if (now.code == 2) {
            if (jpg == null || jpg.length < len) jpg = new byte[len + 65536]; d.get(jpg, 0, len); if (!jpeg(jpg, len, false)) return;
        } else {
            if (seen++ % 20 == 0) rangeCheck(d, len);
            if (now.code == 1) { bind(0, texA); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_R8, W, H, 0, GLES30.GL_RED, GLES20.GL_UNSIGNED_BYTE, d); d.position(W * H); bind(1, texB); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RG8, W / 2, H / 2, 0, GLES30.GL_RG, GLES20.GL_UNSIGNED_BYTE, d); d.position(0); }
            else { bind(0, texA); if (fmt != now.code) GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, W / 2, H, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, d); else GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, W / 2, H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, d); }
            fmt = now.code;
        }
        GLES20.glUniform1i(u(pIn, "fmt"), fmt); GLES20.glUniform1f(u(pIn, "full"), full ? 1 : 0); toLog();
        if (first) out.started(now); frameDone();
    }
    /** Values outside 16..235 mean the camera sends the full range. */
    private void rangeCheck(ByteBuffer d, int len) { if (!"auto".equals(range)) { full = "full".equals(range); return; } int off = now.code == 3 ? 1 : 0, n = 0, o = 0, lim = now.code == 1 ? W * H : len; for (int i = off; i < lim; i += 1998) { int y = d.get(i) & 255; n++; if (y < 13 || y > 239) o++; } if (o > n / 60) { if (++fullHits >= 3 && !full) { full = true; sense.reset(); turns.reset(); } } else fullHits = Math.max(0, fullHits - 1); }

    private volatile long lastFrame;
    /* ---------- after every new picture ---------- */
    private void frameDone() {
        long t = SystemClock.uptimeMillis(); lastFrame = t; if (frames++ == 0) t0 = t; if (t - t0 >= 1000) { fps = (frames - 1) * 1000f / (t - t0); frames = 0; }
        if (t - lastStat >= 30) { lastStat = t;
            if (statReady) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, stF0); stats.position(0); GLES20.glReadPixels(0, 0, 160, 90, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, stats); stats.position(0); stats.get(stB); int k = sense.push(stB, t); if (k != 0 && senseOn && (k != lastAuto || t - autoAt > 150)) { lastAuto = k; autoAt = t; out.auto(k); } int q = turns.push(stB, t); if (q != 0) out.turned(q); boolean side = turns.pillar && !direct; if (pillar != side) { pillar = side; out.shape(pillar); } }
            GLES20.glUseProgram(pStat); bind(0, logT); GLES20.glUniform1i(u(pStat, "T"), 0); GLES20.glUniform2f(u(pStat, "px"), 1f / W, 1f / H); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, stF0); GLES20.glViewport(0, 0, 160, 90); int sw = Math.min(160, Math.round(90f * W / H)), sh = Math.min(90, Math.round(160f * H / W)); if (sw < 159 || sh < 89) { GLES20.glClearColor(0, 0, 0, 1); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); GLES20.glViewport((160 - sw) / 2, (90 - sh) / 2, sw, sh); } GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3); statReady = true; }
        film(); peak(false); draw();
    }
    private int lastAuto; private long autoAt;
    private void draw() {
        if (marks()) peak(true);
        for (int i = 0; i < 2; i++) { if (win[i] == null) continue; if (!EGL14.eglMakeCurrent(dpy, win[i], win[i], egl)) { win[i] = null; continue; }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES20.glViewport(0, 0, ww[i], wh[i]); GLES20.glClearColor(0, 0, 0, 1); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            if (haveFrame && i == 0) { if (tall == wh[0] > ww[0]) { int w = Math.round(rw * ww[0]), hh = Math.round(rh * wh[0]); paint(Math.round(rx * ww[0]), wh[0] - Math.round(ry * wh[0]) - hh, w, hh, m, a, b, p, d, fc, pk, true); } }      // while the phone is turning, the page has not said yet where the picture goes
            else if (haveFrame) { float k = Math.min(ww[i] / still, wh[i]); int w = Math.round(k * still), hh = Math.round(k); paint((ww[i] - w) / 2, (wh[i] - hh) / 2, w, hh, mc, 2, 2, 0, 1, 0, 0, false); }
            EGL14.eglSwapBuffers(dpy, win[i]); }
    }
    private void paint(int x, int y, int w, int hh, float[] m, float a, float b, float p, float d, float fc, float pk, boolean scope) {
        GLES30.glBindVertexArray(vao); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glViewport(x, y, w, hh); GLES20.glUseProgram(pView); bind(0, logT); GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutT);
        GLES20.glUniform1i(u(pView, "T"), 0); GLES20.glUniform1i(u(pView, "L"), 1); GLES20.glActiveTexture(GLES20.GL_TEXTURE2); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mkT); GLES20.glUniform1i(u(pView, "K"), 2); GLES20.glUniform1i(u(pView, "curve"), sample ? 0 : realCurve); GLES20.glUniformMatrix3fv(u(pView, "gam"), 1, false, sample ? GAM[5] : realGam, 0);
        GLES20.glUniform1f(u(pView, "lutN"), sample ? 0 : lutN); GLES20.glUniform1f(u(pView, "ma"), a); GLES20.glUniform1f(u(pView, "mb"), b); GLES20.glUniform1f(u(pView, "p"), p); GLES20.glUniform1f(u(pView, "d"), d); GLES20.glUniform1f(u(pView, "fc"), fc); GLES20.glUniform1f(u(pView, "pk"), pk);
        GLES20.glUniform4fv(u(pView, "M"), 1, m, 0); GLES20.glUniform1f(u(pView, "clipC"), sense.clip); GLES20.glUniform2f(u(pView, "zo"), zx, zy); GLES20.glUniform1f(u(pView, "zm"), zm); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
        boolean wa = a < .5f, wb = b < .5f && p > 0; if (scope && (wa || wb)) {
            float l = 0, r = 1; if (!(wa && wb) && a != b) { if (wa) { if (d > 0) l = p; else r = 1 - p; } else { if (d > 0) r = p; else l = 1 - p; } }
            GLES30.glBindVertexArray(vaoW); GLES20.glViewport(x, y, w, Math.round(hh * .52f)); GLES20.glUseProgram(pWave); bind(0, logT); GLES20.glUniform1i(u(pWave, "T"), 0); GLES20.glUniform4fv(u(pWave, "M"), 1, m, 0); GLES20.glUniform2f(u(pWave, "lim"), l, r); GLES20.glUniform1f(u(pWave, "ps"), Math.max(2, w / 300f)); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 320 * 136); GLES20.glDisable(GLES20.GL_BLEND); GLES30.glBindVertexArray(vao); }
    }
    /** saves what the client would see, the long side 960 */
    void still(File f) { post(() -> { if (!haveFrame) return; final int w = still >= 1 ? 960 : Math.round(480 * still) * 2, hh = still >= 1 ? Math.round(480 / still) * 2 : 960; int t = tex(true); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, hh, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null); int fb = fbo(t); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb); paint(0, 0, w, hh, mc, 2, 2, 0, 1, 0, 0, false);
        ByteBuffer px = ByteBuffer.allocateDirect(w * hh * 4); GLES20.glReadPixels(0, 0, w, hh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px); GLES20.glDeleteFramebuffers(1, new int[]{fb}, 0); GLES20.glDeleteTextures(1, new int[]{t}, 0);
        new Thread(() -> { try { Bitmap m = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888); px.position(0); m.copyPixelsFromBuffer(px); android.graphics.Matrix q = new android.graphics.Matrix(); q.postScale(1, -1); Bitmap o = Bitmap.createBitmap(m, 0, 0, w, hh, q, false); ByteArrayOutputStream bo = new ByteArrayOutputStream(); o.compress(Bitmap.CompressFormat.JPEG, 86, bo); f.getParentFile().mkdirs(); Shoots.write(f, bo.toByteArray()); } catch (Exception e) { err = String.valueOf(e); } }).start(); }); }
    String info() { StringBuilder s = new StringBuilder(); Formats.F f = now; s.append("Picture: ").append(sample ? "practice" : f == null ? "none" : f.toString()).append(String.format(Locale.ROOT, ", shown %.1f fps", fps)); long x = uvc; if (x != 0 && f != null) { long[] c = Uvc.counts(x); s.append("\nFrames ").append(c[0]).append(", skipped ").append(c[1]).append(", broken ").append(c[2]).append("\nRange: ").append(full ? "full" : "limited"); }
        s.append(String.format(Locale.ROOT, "\nPicture size %d x %d, noise %.1f/%.1f/%.1f, sharp from %.2f", W, H, peaks.noise[1] * 255, peaks.noise[3] * 255, peaks.noise[5] * 255, peaks.limit(kind())));
        s.append(String.format(Locale.ROOT, "\nClip %.3f, change %.0f/%.0f, movement %.1f, detail %.2f", sense.clip, sense.dbgMed, sense.dbgSpread, sense.dbgMove, sense.dbgDetail)).append(String.format(Locale.ROOT, "\nTurn %.2f, %.2f, %.2f%s", turns.dbg0, turns.dbgR, turns.dbgL, turns.pillar ? ", vertical HDMI" : "")).append(String.format(Locale.ROOT, "\nCamera controls %x", camCan)).append("\nGraphics: ").append(gpu); if (!allFormats.isEmpty()) s.append("\nAdapter offers: ").append(allFormats.replace(";", ", ")); if (!err.isEmpty()) s.append("\nError: ").append(err); return s.toString(); }
}
