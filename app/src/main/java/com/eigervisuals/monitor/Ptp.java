package com.eigervisuals.monitor;
import android.hardware.usb.*;
import android.os.SystemClock;
import java.io.IOException;
import java.nio.*;
import java.util.*;
/**
 * A Fujifilm camera over USB in tether mode: its live picture, focus where you tap, and starting and stopping a movie on its own card.
 * Standard picture transfer protocol, plus the Fujifilm codes that the open source projects libgphoto2, libfuji, ptp (mikefsq) and
 * fuji-ptp-notes documented. The app checks what the camera lists before it sends anything, never takes stills and never changes a setting
 * other than the size of the live picture, the focus point, and what the person changes from the phone: the lens, the exposure, or a setting in the list.
 */
final class Ptp extends Thread {
    interface Out { void state(boolean on, Ptp p, int battery); void exposureChanged(); void picture(byte[] jpeg); void focused(int result); void movie(boolean on, boolean ok); void focusTurned(); void slid(int kind, String text, float at, String error); void panel(List<Row> rows, List<String[]> cards, String error); }
    /** one setting of the camera, with what it can be set to */
    static final class Row { int prop; String name, now; boolean locked; final List<Long> values = new ArrayList<>(); final List<String> texts = new ArrayList<>(); }
    /** the USB connection, so that a test can stand in for it */
    interface Link { boolean open(); int send(byte[] b, int n); int receive(byte[] b, int ms); void close(); }
    static final class Code extends IOException { final int code; Code(int op, int c) { super(String.format("%04x -> %04x", op, c)); code = c; } }
    private static final int START_MOVIE = 0x9020, STOP_MOVIE = 0x9021, ACTION = 0xD208, AREA = 0xD395, PRIORITY = 0xD207, LENS = 0xD171, FOCUS_MODE = 0x500A, ISO = 0x500F, IRIS = 0x5007, SHUTTER = 0x500D, BIAS = 0x5010, PROGRAM = 0x500E, MOVIE_CARD = 0xD24E, BUSY = 0x2019, LIVE = 0x80000001, PREVIEWS = 0x10000002;
    private static final int[] EXPOSURE = {0x5007, 0x500D, 0x500F, 0xD02A, 0xD02B, 0xD240, 0xD218, 0xD219}, SHOWN = {0x500A, 0xD16E, 0xD174, 0xD207, 0xD209, 0xD20C, 0xD20D, 0xD211, 0xD212, 0xD22A};
    private final Link c; private final Out out; private int tx; private volatile boolean run = true; private volatile int want = 0; private volatile float[] tap; final boolean picture;
    private final Set<Integer> ops = new TreeSet<>(), props = new TreeSet<>(), actions = new TreeSet<>(); String model = ""; private volatile String lastErr = "", area = ""; private final Map<Integer, String> vals = Collections.synchronizedMap(new TreeMap<>());
    private boolean live, byStore; volatile boolean host, kept; private int liveTx; volatile int frames; volatile boolean focus, movie;
    Ptp(Link l, Out o, boolean picture) { super("camera"); c = l; out = o; this.picture = picture; }

    static UsbInterface find(UsbDevice d) { for (int i = 0; i < d.getInterfaceCount(); i++) if (d.getInterface(i).getInterfaceClass() == 6) return d.getInterface(i); return null; }
    static Link usb(UsbDevice d, UsbDeviceConnection c) {
        final UsbInterface inf = find(d); return new Link() { UsbEndpoint in, ep;
            public boolean open() { if (inf == null || !c.claimInterface(inf, true)) return false; for (int i = 0; i < inf.getEndpointCount(); i++) { UsbEndpoint e = inf.getEndpoint(i); if (e.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) { if (e.getDirection() == UsbConstants.USB_DIR_IN) in = e; else ep = e; } } return in != null && ep != null; }
            public int send(byte[] b, int n) { return c.bulkTransfer(ep, b, n, 1500); }
            public int receive(byte[] b, int ms) { return c.bulkTransfer(in, b, b.length, ms); }
            public void close() { if (inf != null) c.releaseInterface(inf); c.close(); } };
    }
    boolean canRecord() { return movie; }
    void record(boolean on) { if (movie) { want = on ? 1 : 2; } }
    /** a place in the camera's picture, 0..1 from the top left */
    boolean focusAt(float x, float y) { if (!focus) return false; tap = new float[]{x, y}; return true; }
    void end() { run = false; }
    /** A finger pulls the focus (0) or the exposure (1). Focus moves by parts of the picture's width, exposure by steps. */
    void slide(int kind, double v, int phase, String what) { if (phase == 0) { Slide s = new Slide(); s.kind = kind; s.v = v; s.what = what; slide = s; } else { Slide s = slide; if (s != null) { s.v = v; if (phase == 2) s.end = true; } } }
    private static final class Slide { int kind, prop; volatile double v; volatile boolean end; String what; boolean ready, dead; int no; long last; Desc d; int from; long[] list; }
    private volatile Slide slide; private volatile boolean wantPanel, wantBack; private final Queue<long[]> changes = new java.util.concurrent.ConcurrentLinkedQueue<>();
    void panel() { wantPanel = true; } void change(int prop, long v) { changes.add(new long[]{prop, v}); } void release() { wantBack = true; }

    /* ---------- the protocol ---------- */
    private byte[] cmd(int op, int... p) throws IOException { return cmd(op, null, p); }
    private final byte[] buf = new byte[16384];
    private byte[] cmd(int op, byte[] data, int... p) throws IOException {
        int id = tx++; ByteBuffer b = ByteBuffer.allocate(12 + p.length * 4).order(ByteOrder.LITTLE_ENDIAN); b.putInt(12 + p.length * 4).putShort((short) 1).putShort((short) op).putInt(id); for (int x : p) b.putInt(x);
        if (c.send(b.array(), b.capacity()) != b.capacity()) throw new IOException("send");
        if (data != null) { ByteBuffer d = ByteBuffer.allocate(12 + data.length).order(ByteOrder.LITTLE_ENDIAN); d.putInt(12 + data.length).putShort((short) 2).putShort((short) op).putInt(id).put(data); if (c.send(d.array(), d.capacity()) != d.capacity()) throw new IOException("send"); }
        byte[] got = new byte[0];
        for (int k = 0; k < 6; k++) {
            int n = c.receive(buf, 2500); if (n < 12) { if (n == 0) continue; throw new IOException("answer " + n); }
            ByteBuffer q = ByteBuffer.wrap(buf, 0, n).order(ByteOrder.LITTLE_ENDIAN); int len = q.getInt(), type = q.getShort(), code = q.getShort() & 0xffff;
            if (type == 2) { if (len < 12 || len > 24 << 20) throw new IOException("length"); got = new byte[len - 12]; int have = Math.min(n - 12, got.length); System.arraycopy(buf, 12, got, 0, have); while (have < got.length) { n = c.receive(buf, 2500); if (n <= 0) throw new IOException("short"); int t = Math.min(n, got.length - have); System.arraycopy(buf, 0, got, have, t); have += t; } }
            else if (type == 3) { if (code != 0x2001 && !(op == 0x1002 && code == 0x201E)) throw new Code(op, code); return got; }
        }
        throw new IOException("no answer");
    }
    private void set16(int prop, int v) throws IOException { cmd(0x1016, new byte[]{(byte) v, (byte) (v >> 8)}, prop); }
    private int get16(int prop) throws IOException { byte[] b = cmd(0x1015, prop); if (b.length < 2) throw new IOException("empty"); return (b[0] & 255) | (b[1] & 255) << 8; }
    static String str(ByteBuffer b) { int n = b.get() & 255; StringBuilder s = new StringBuilder(); for (int i = 0; i < n; i++) { char ch = b.getChar(); if (ch != 0) s.append(ch); } return s.toString(); }
    static byte[] str(String s) { ByteBuffer b = ByteBuffer.allocate(1 + s.length() * 2 + 2).order(ByteOrder.LITTLE_ENDIAN); b.put((byte) (s.length() + 1)); for (int i = 0; i < s.length(); i++) b.putChar(s.charAt(i)); b.putChar((char) 0); return b.array(); }
    private static void arr(ByteBuffer b, Set<Integer> o) { int n = b.getInt(); if (n < 0 || n > 4000) throw new BufferUnderflowException(); for (int i = 0; i < n; i++) { int v = b.getShort() & 0xffff; if (o != null) o.add(v); } }
    static String device(byte[] d, Set<Integer> ops, Set<Integer> props) { ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); b.getShort(); b.getInt(); b.getShort(); str(b); b.getShort(); arr(b, ops); arr(b, null); arr(b, props); arr(b, null); arr(b, null); str(b); return str(b); }
    private static String hex(byte[] d) { StringBuilder s = new StringBuilder(); for (int i = 0; i < Math.min(d.length, 24); i++) s.append(String.format("%02x", d[i])); return s.toString(); }
    /** Fujifilm writes the battery as text such as "85,0,0" */
    static int battery(byte[] d) { try { String s = str(ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)); int v = Integer.parseInt(s.split(",")[0].trim()); return v >= 0 && v <= 100 ? v : 0; } catch (RuntimeException e) { return 0; } }

    /* ---------- what the camera can do ---------- */
    /** the values a 16 bit setting may take, empty when it cannot be written */
    static Set<Integer> choices(byte[] d) { Set<Integer> o = new TreeSet<>(); try { ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); b.getShort(); if (b.getShort() != 4 || b.get() != 1) return o; b.getShort(); b.getShort(); if (b.get() != 2) return o; int n = b.getShort() & 0xffff; while (n-- > 0) o.add(b.getShort() & 0xffff); } catch (BufferUnderflowException e) { o.clear(); } return o; }
    /** The focus point is text, "across,up,size", with the middle of the picture at 0,0. Returns now, lowest, highest, step, or null. */
    static int[][] area(byte[] d) { try { ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); b.getShort(); if ((b.getShort() & 0xffff) != 0xFFFF || b.get() != 1) return null; str(b); int[][] o = new int[4][]; o[0] = three(str(b)); if (b.get() != 1) return null; for (int i = 1; i < 4; i++) o[i] = three(str(b)); return o[3][0] < 1 || o[3][1] < 1 || o[1][0] >= o[2][0] || o[1][1] >= o[2][1] ? null : o; } catch (RuntimeException e) { return null; } }
    private static int[] three(String s) { String[] p = s.trim().split(","); if (p.length != 3) throw new NumberFormatException(); return new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim())}; }
    /** the focus cell under a point of the picture, counted from the bottom left as the camera does */
    static String cell(int[][] a, float x, float y) { int[] r = new int[2]; float[] p = {x, 1 - y}; for (int i = 0; i < 2; i++) { int st = a[3][i], n = (a[2][i] - a[1][i]) / st + 1; r[i] = a[1][i] + st * Math.max(0, Math.min(n - 1, (int) Math.floor(p[i] * n))); } return r[0] + "," + r[1] + "," + a[0][2]; }

    /** a number setting: what it is now and what it may be */
    static final class Desc { int type; boolean rw; long now, lo, hi, step = 1; long[] list = new long[0]; boolean moves() { return rw && (list.length > 1 || hi > lo); } }
    static Desc desc(byte[] d) { try { ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); Desc o = new Desc(); b.getShort(); o.type = b.getShort() & 0xffff; if (o.type < 1 || o.type > 6) return null; o.rw = b.get() == 1; num(b, o.type); o.now = num(b, o.type); int f = b.get();
        if (f == 1) { o.lo = num(b, o.type); o.hi = num(b, o.type); o.step = Math.max(1, num(b, o.type)); } else if (f == 2) { int n = b.getShort() & 0xffff; TreeSet<Long> s = new TreeSet<>(); while (n-- > 0) s.add(num(b, o.type)); o.list = new long[s.size()]; int i = 0; for (long v : s) o.list[i++] = v; if (i > 0) { o.lo = o.list[0]; o.hi = o.list[i - 1]; } } return o; } catch (RuntimeException e) { return null; } }
    private static long num(ByteBuffer b, int type) { switch (type) { case 1: return b.get(); case 2: return b.get() & 255; case 3: return b.getShort(); case 4: return b.getShort() & 0xffff; case 5: return b.getInt(); default: return b.getInt() & 0xffffffffL; } }
    /** the last things that were asked of the camera and what it said, for the technical information */
    private final ArrayDeque<String> notes = new ArrayDeque<>(); private final long born = SystemClock.uptimeMillis();
    private void note(String t) { synchronized (notes) { notes.add(String.format(Locale.ROOT, "%.1f %s", (SystemClock.uptimeMillis() - born) / 1000.0, t)); while (notes.size() > 40) notes.poll(); } }
    /** Not every camera lists all it has, so it is asked even when a setting is missing from its list. */
    private final Set<Integer> none = new HashSet<>();
    private Desc read(int prop) throws IOException { if (none.contains(prop)) return null; try { byte[] b = cmd(0x1014, prop); Desc d = desc(b); note(String.format("read %04x %s", prop, d == null ? "? " + hex(b) : "type " + d.type + (d.rw ? "" : " locked") + " now " + d.now + (d.list.length > 0 ? ", " + d.list.length + " values" : "") + " " + d.lo + ".." + d.hi + " step " + d.step)); if (d != null) props.add(prop); return d; } catch (Code e) { lastErr = e.getMessage(); note(lastErr + String.format(" for %04x", prop)); if (!props.contains(prop)) none.add(prop); return null; } }
    private void write(int prop, int type, long v) throws IOException { try { write1(prop, type, v); note(String.format("set %04x to %d", prop, v)); } catch (Code e) { note(String.format("set %04x to %d: %s", prop, v, e.getMessage())); throw e; } }
    private void write1(int prop, int type, long v) throws IOException { int n = type < 3 ? 1 : type < 5 ? 2 : 4; byte[] b = new byte[n]; for (int i = 0; i < n; i++) b[i] = (byte) (v >> 8 * i); try { cmd(0x1016, b, prop); } catch (Code e) { if (e.code == BUSY) { pause(25); cmd(0x1016, b, prop); } else if (takeOver()) cmd(0x1016, b, prop); else throw e; } }
    /** Some settings can only be changed while the phone is in control. The person sees that on the screen and can give it back. */
    private boolean takeOver() throws IOException { if (host || rolling || !props.contains(PRIORITY)) return false; try { if (get16(PRIORITY) != 1) return false; set16(PRIORITY, 2); host = kept = true; out.state(true, this, bat); return true; } catch (Code e) { lastErr = e.getMessage(); return false; } }
    private int bat, focusMode, autoMode;
    static String text(int prop, long v) { switch (prop) {
        case ISO: return v > 0 && v < 1 << 24 ? "ISO " + v : "ISO Auto"; case IRIS: return v > 0 && v < 0xFFFF ? "f/" + (v % 100 == 0 ? "" + v / 100 : v % 10 == 0 ? "" + v / 100 + "." + v / 10 % 10 : String.format(Locale.ROOT, "%.2f", v / 100.0)) : "Auto";
        case SHUTTER: return v <= 0 || v > 4000000000L ? "Auto" : v < 400000 ? "1/" + Math.round(1e6 / v) : String.format(Locale.ROOT, "%.1f s", v / 1e6); case BIAS: return String.format(Locale.ROOT, "%+.1f EV", v / 1000.0);
        case FOCUS_MODE: return v == 1 ? "MF" : v == 0x8001 ? "AF-S" : v == 0x8002 ? "AF-C" : "" + v; default: return "" + v; } }

    private void slideNow(Slide s) throws IOException {
        boolean end = s.end; double v = s.v; String bad = "The camera did not accept that.";
        try {
            if (!s.ready) { s.ready = true; bad = s.kind == 0 ? lensReady(s) : exposureReady(s); if (!bad.isEmpty()) { s.dead = true; out.slid(s.kind, "", -1, bad); } }
            if (!s.dead) { bad = "The camera did not accept that."; long t; float at;
                if (s.kind == 0) { t = s.d.now + Math.round(v * (s.d.hi - s.d.lo) * .6 / s.d.step) * s.d.step; t = Math.max(s.d.lo, Math.min(s.d.hi, t)); at = (float) (t - s.d.lo) / (s.d.hi - s.d.lo); } else { int i = Math.max(0, Math.min(s.list.length - 1, s.from + (int) Math.round(v))); t = s.list[i]; at = i / (float) (s.list.length - 1); }
                if (t != s.last) { try { write(s.prop, s.d.type, t); } catch (Code e) { if (e.code != BUSY && ++s.no > 2) throw e; lastErr = e.getMessage(); if (!end) return; pause(120); write(s.prop, s.d.type, t); }      // the lens may still be on its way: the next round sends the newest place
                    s.last = t; vals.put(s.prop, "" + t); out.slid(s.kind, s.kind == 0 ? "" : text(s.prop, t), at, ""); } }
        } catch (Code e) { lastErr = e.getMessage(); s.dead = true; out.slid(s.kind, "", -1, bad); }
        if (end && slide == s) slide = null;
    }
    private String lensReady(Slide s) throws IOException {
        s.prop = LENS; Desc m = read(FOCUS_MODE);
        if (m != null && m.now != 1) { boolean can = m.rw && Arrays.binarySearch(m.list, 1) >= 0; if (!can && takeOver()) { m = read(FOCUS_MODE); can = m != null && (m.now == 1 || m.rw && Arrays.binarySearch(m.list, 1) >= 0); } if (!can) return "Set the focus on the camera to manual (M), then slide."; if (m.now != 1) { write(FOCUS_MODE, m.type, 1); autoMode = (int) m.now; } }
        focusMode = 1; s.d = read(LENS); if ((s.d == null || !s.d.moves()) && takeOver()) s.d = read(LENS); if (s.d == null || !s.d.moves()) return "This camera does not let the phone move the lens."; s.last = s.d.now; return "";
    }
    private String exposureReady(Slide s) throws IOException {
        for (int round = 0; round < 2; round++) { Desc g = read(PROGRAM); int[] order = "iso".equals(s.what) ? new int[]{ISO} : "iris".equals(s.what) ? new int[]{IRIS} : "bias".equals(s.what) ? new int[]{BIAS} : g != null && g.now != 1 ? new int[]{BIAS, ISO, IRIS} : new int[]{ISO, IRIS, BIAS};
            for (int p : order) { Desc d = read(p); if (d == null || !d.moves()) continue; long[] l = d.list; if (l.length == 0) { int n = (int) Math.min(400, (d.hi - d.lo) / d.step + 1); l = new long[n]; for (int i = 0; i < n; i++) l[i] = d.lo + i * d.step; }
                ArrayList<Long> k = new ArrayList<>(); for (long x : l) if (p == BIAS || x > 0 && x < (p == ISO ? 1 << 24 : 0xFFFF)) k.add(x); if (k.size() < 2) continue; if (p == IRIS) Collections.reverse(k);      // a smaller number is brighter
                s.prop = p; s.d = d; s.list = new long[k.size()]; long seek = p == ISO && (d.now <= 0 || d.now >= 1 << 24) ? 800 : d.now, near = Long.MAX_VALUE; for (int i = 0; i < k.size(); i++) { s.list[i] = k.get(i); long a = Math.abs(s.list[i] - seek); if (a < near) { near = a; s.from = i; } } s.last = d.now; out.slid(1, text(p, d.now), s.from / (float) (s.list.length - 1), ""); return ""; }
            if (!takeOver()) break; }
        return "The dials on the camera hold the exposure. Set the ISO dial to C or A, or the aperture ring to A.";
    }
    private static final int[] LIST = {FOCUS_MODE, ISO, IRIS, SHUTTER, BIAS, MOVIE_CARD}; private static final String[] NAMES = {"Focus", "ISO", "Aperture", "Shutter", "Exposure compensation", "Movie card"};
    private void panelNow(String error) throws IOException {
        List<Row> rows = new ArrayList<>(); for (int i = 0; i < LIST.length; i++) { Desc d = read(LIST[i]); if (d == null) continue; Row r = new Row(); r.prop = LIST[i]; r.name = NAMES[i]; r.now = text(r.prop, d.now); r.locked = !d.rw || d.list.length < 2; if (!r.locked) for (long v : d.list) { r.values.add(v); r.texts.add(text(r.prop, v)); } if (!r.locked && !r.values.contains(d.now)) { r.values.add(0, d.now); r.texts.add(0, r.now); } rows.add(r); if (r.prop == FOCUS_MODE) focusMode = (int) d.now; }
        List<String[]> cards = new ArrayList<>(); try { ByteBuffer b = ByteBuffer.wrap(cmd(0x1004)).order(ByteOrder.LITTLE_ENDIAN); int n = Math.min(8, b.getInt()); for (int i = 0; i < n; i++) { int id = b.getInt(); try { ByteBuffer q = ByteBuffer.wrap(cmd(0x1005, id)).order(ByteOrder.LITTLE_ENDIAN); q.getShort(); q.getShort(); q.getShort(); long max = q.getLong(), free = q.getLong(); q.getInt(); String a = "", l = ""; try { a = str(q); l = str(q); } catch (RuntimeException ignored) { } if (max > 0) cards.add(new String[]{(a + " " + l).trim(), String.format(Locale.ROOT, "%.1f", free / 1e9), String.format(Locale.ROOT, "%.0f", max / 1e9)}); } catch (Code | RuntimeException e) { lastErr = "card " + e.getMessage(); } } } catch (Code | RuntimeException e) { lastErr = "cards " + e.getMessage(); }
        out.panel(rows, cards, error);
    }

    /** One of the camera's button actions: choose it, then press. If the camera refuses, the app takes control for this one moment. */
    private void press(int action) throws IOException { try { press1(action); } catch (Code e) { if (host || !props.contains(PRIORITY) || get16(PRIORITY) != 1) throw e; set16(PRIORITY, 2); host = true; press1(action); } }
    private void press1(int action) throws IOException { set16(ACTION, action); for (int i = 0; ; i++) try { cmd(0x100E, 0, 0); return; } catch (Code e) { if (e.code != BUSY || i > 60) throw e; pause(40); } }
    private void giveBack() { if (host) try { set16(PRIORITY, 1); host = kept = false; } catch (IOException e) { lastErr = e.getMessage(); } }
    private static void pause(int ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

    private void focusNow(float[] t) throws IOException {
        int result = 2; try {
            if (autoMode != 0) { try { set16(FOCUS_MODE, autoMode); focusMode = autoMode; } catch (Code e) { lastErr = e.getMessage(); } autoMode = 0; }      // sliding put the camera on manual, a touch wants autofocus again
            try { int[][] a = area(cmd(0x1014, AREA)); if (a != null) { String s = cell(a, t[0], t[1]); area = s + " of " + a[1][0] + ".." + a[2][0] + ", " + a[1][1] + ".." + a[2][1]; try { cmd(0x1016, str(s), AREA); } catch (Code e) { area += " refused"; lastErr = e.getMessage(); } } else area = "not readable"; } catch (Code e) { area = "none"; }
            int mode = 0x8001; try { mode = get16(0x500A); } catch (Code ignored) { }
            int on = mode == 1 ? 0xA000 : model.trim().equals("X-Pro2") ? 0x9100 : 0x9300, off = on == 0xA000 ? 6 : on == 0x9100 ? 1 : 5; if (!actions.contains(on) || !actions.contains(off)) { on = 0x200; off = 4; }
            press(on); try { long end = SystemClock.uptimeMillis() + 2500; int s = 1; while (s == 1 && SystemClock.uptimeMillis() < end) { s = get16(0xD209); if (s == 1) { pause(15); if (live) frame(); } } result = s == 2 ? 1 : s == 3 ? 0 : 2; note("focus at " + area + ", mode " + mode + ", status " + s); } catch (Code e) { result = 2; } finally { press(off); }
        } catch (Code e) { lastErr = e.getMessage(); note("focus at " + area + ": " + lastErr); result = 0; } finally { if (!rolling && !kept) giveBack(); out.focused(result); }
    }
    private boolean rolling; private int polls;
    private void movieNow(boolean on) throws IOException {
        try { if (ops.contains(START_MOVIE) && ops.contains(STOP_MOVIE)) cmd(on ? START_MOVIE : STOP_MOVIE); else press(on ? 0x800 : 0x80); rolling = on; if (!on && !kept) giveBack(); out.movie(on, true); }
        catch (Code e) { lastErr = "movie " + e.getMessage(); if (on && host) { giveBack(); out.state(true, this, bat); try { press(0x800); rolling = true; out.movie(true, true); return; } catch (Code x) { lastErr = "movie " + x.getMessage(); giveBack(); } } if (!on) rolling = false; out.movie(on, false); }
    }

    /* ---------- the live picture ---------- */
    private void startLive() throws IOException { try { set16(0xD174, 1); } catch (Code ignored) { } try { set16(0xD173, 1); } catch (Code ignored) { } for (int i = 0; ; i++) { liveTx = tx; try { cmd(0x101C, 0, 0); live = true; return; } catch (Code e) { lastErr = "live " + e.getMessage(); if (i == 4) return; pause(100); } } }
    private int misses;
    private boolean frame() throws IOException {
        int h = LIVE; try {
            if (byStore) { byte[] b = cmd(0x1007, PREVIEWS, 0, 0); ByteBuffer q = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); int n = b.length >= 4 ? q.getInt() : 0; if (n < 1 || n > 500 || b.length < 4 + n * 4) { miss(); return false; } for (int i = 0; i < n; i++) { int x = q.getInt(); if (i < n - 1) try { cmd(0x100B, x, 0); } catch (Code ignored) { } h = x; } }
            else cmd(0x1008, h);
            byte[] j = null; for (int i = 0; j == null; i++) try { j = cmd(0x1009, h); } catch (Code e) { if (e.code != BUSY && e.code != 0x200F || i > 8) throw e; pause(2); }
            try { cmd(0x100B, h, 0); } catch (Code ignored) { }
            if (j.length > 4 && (j[0] & 255) == 0xFF && (j[1] & 255) == 0xD8) { misses = 0; frames++; out.picture(j); return true; } miss(); return false;
        } catch (Code e) { if (e.code != 0x2009 && e.code != BUSY && e.code != 0x200F) lastErr = e.getMessage(); miss(); return false; }
    }
    private void miss() { if (++misses > 400 && frames == 0) { byStore = !byStore; misses = 0; } pause(6); }

    @Override public void run() {
        try {
            if (!c.open()) throw new IOException("claim");
            tx = 0; cmd(0x1002, 1); model = device(cmd(0x1001), ops, props); try { actions.addAll(choices(cmd(0x1014, ACTION))); } catch (Code e) { lastErr = e.getMessage(); }
            focus = actions.contains(0x9300) || actions.contains(0x200); movie = ops.contains(START_MOVIE) && ops.contains(STOP_MOVIE) || actions.contains(0x800) && actions.contains(0x80);
            for (int p : SHOWN) try { vals.put(p, hex(cmd(0x1015, p))); } catch (Code ignored) { }
            if (picture && ops.contains(0x101C)) startLive();
            int turn = 0; String lens = null; long full = 0, look = 0; Map<Integer, String> exp = new HashMap<>(); out.state(true, this, 0);
            while (run) {
                int w = want; if (w != 0) { want = 0; movieNow(w == 1); }
                float[] t = tap; if (t != null) { tap = null; focusNow(t); }
                Slide sl = slide; if (sl != null) { slideNow(sl); lens = null; }
                long[] ch = changes.poll(); if (ch != null) { String e = ""; try { Desc d = read((int) ch[0]); if (d == null) throw new Code(0x1016, 0x200A); write((int) ch[0], d.type, ch[1]); } catch (Code x) { lastErr = x.getMessage(); e = "The camera did not accept that."; } panelNow(e); wantPanel = false; }
                if (wantPanel) { wantPanel = false; panelNow(""); } if (wantBack) { wantBack = false; giveBack(); out.state(true, this, bat); }
                if (live) frame(); else pause(40); long now = SystemClock.uptimeMillis();
                if (now - look > 40 && slide == null) { look = now; if ((polls++ & 1) == 0 && focusMode == 1 && props.contains(LENS)) try { String v = hex(cmd(0x1015, LENS)); if (lens != null && !lens.equals(v)) out.focusTurned(); lens = v; } catch (Code x) { focusMode = 0; } else for (int k = 0; k < EXPOSURE.length; k++) { int p = EXPOSURE[turn++ % EXPOSURE.length]; if (!props.contains(p)) continue; try { String v = hex(cmd(0x1015, p)), o = exp.put(p, v); vals.put(p, v); if (o != null && !o.equals(v)) out.exposureChanged(); } catch (Code x) { props.remove(p); } break; } }      // one at a time, so the picture does not wait
                if (now - full > 5000 || full == 0) { full = now; try { focusMode = get16(FOCUS_MODE); } catch (Code ignored) { } if (props.contains(0xD36A)) try { byte[] v = cmd(0x1015, 0xD36A); vals.put(0xD36A, hex(v)); int n = battery(v); if (n != bat) { bat = n; out.state(true, this, bat); } } catch (Code x) { lastErr = x.getMessage(); } }
            }
        } catch (Exception e) { lastErr = String.valueOf(e.getMessage()); }
        finally { try { if (rolling) movieNow(false); if (live) cmd(0x1018, liveTx); giveBack(); cmd(0x1003); } catch (Exception ignored) { } c.close(); out.state(false, this, 0); }
    }
    boolean live() { return live; }
    String info() { StringBuilder s = new StringBuilder("Camera: " + model + (live ? ", live picture, " + frames + " frames" + (byStore ? " from the store" : "") : ", no live picture") + (movie ? ", can record from here" : ", no record command listed") + (focus ? ", can focus from here" : ", no focus command listed") + (area.isEmpty() ? "" : ", focus point " + area) + "\nCommands:"); for (int o : ops) s.append(String.format(" %04x", o)); s.append("\nActions:"); for (int o : actions) s.append(String.format(" %x", o)); s.append("\nSettings:"); Set<Integer> all = new TreeSet<>(props); synchronized (vals) { all.addAll(vals.keySet()); for (int p : all) { String v = vals.get(p); s.append(String.format(" %04x", p)); if (v != null) s.append('=').append(v); } } if (!lastErr.isEmpty()) s.append("\nCamera message: ").append(lastErr); synchronized (notes) { for (String t : notes) s.append("\n").append(t); } return s.toString(); }
}
