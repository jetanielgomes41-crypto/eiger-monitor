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
 * other than the size of the live picture, the focus point, and for the moment of a command who is in control.
 */
final class Ptp extends Thread {
    interface Out { void state(boolean on, Ptp p, int battery); void exposureChanged(); void picture(byte[] jpeg); void focused(int result); void movie(boolean on, boolean ok); }
    /** the USB connection, so that a test can stand in for it */
    interface Link { boolean open(); int send(byte[] b, int n); int receive(byte[] b, int ms); void close(); }
    static final class Code extends IOException { final int code; Code(int op, int c) { super(String.format("%04x -> %04x", op, c)); code = c; } }
    private static final int START_MOVIE = 0x9020, STOP_MOVIE = 0x9021, ACTION = 0xD208, AREA = 0xD395, PRIORITY = 0xD207, BUSY = 0x2019, LIVE = 0x80000001, PREVIEWS = 0x10000002;
    private static final int[] EXPOSURE = {0x5007, 0x500D, 0x500F, 0xD02A, 0xD02B, 0xD240, 0xD218, 0xD219}, SHOWN = {0x500A, 0xD16E, 0xD174, 0xD207, 0xD209, 0xD20C, 0xD20D, 0xD211, 0xD212, 0xD22A};
    private final Link c; private final Out out; private int tx; private volatile boolean run = true; private volatile int want = 0; private volatile float[] tap; final boolean picture;
    private final Set<Integer> ops = new TreeSet<>(), props = new TreeSet<>(), actions = new TreeSet<>(); String model = ""; private volatile String lastErr = "", area = ""; private final Map<Integer, String> vals = Collections.synchronizedMap(new TreeMap<>());
    private boolean live, byStore, host; private int liveTx; volatile int frames; volatile boolean focus, movie;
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

    /** One of the camera's button actions: choose it, then press. If the camera refuses, the app takes control for this one moment. */
    private void press(int action) throws IOException { try { press1(action); } catch (Code e) { if (host || !props.contains(PRIORITY) || get16(PRIORITY) != 1) throw e; set16(PRIORITY, 2); host = true; press1(action); } }
    private void press1(int action) throws IOException { set16(ACTION, action); for (int i = 0; ; i++) try { cmd(0x100E, 0, 0); return; } catch (Code e) { if (e.code != BUSY || i > 60) throw e; pause(40); } }
    private void giveBack() { if (host) try { set16(PRIORITY, 1); host = false; } catch (IOException e) { lastErr = e.getMessage(); } }
    private static void pause(int ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

    private void focusNow(float[] t) throws IOException {
        int result = 2; try {
            try { int[][] a = area(cmd(0x1014, AREA)); if (a != null) { String s = cell(a, t[0], t[1]); area = s + " of " + a[1][0] + ".." + a[2][0] + ", " + a[1][1] + ".." + a[2][1]; try { cmd(0x1016, str(s), AREA); } catch (Code e) { area += " refused"; lastErr = e.getMessage(); } } else area = "not readable"; } catch (Code e) { area = "none"; }
            int mode = 0x8001; try { mode = get16(0x500A); } catch (Code ignored) { }
            int on = mode == 1 ? 0xA000 : model.trim().equals("X-Pro2") ? 0x9100 : 0x9300, off = on == 0xA000 ? 6 : on == 0x9100 ? 1 : 5; if (!actions.contains(on) || !actions.contains(off)) { on = 0x200; off = 4; }
            press(on); try { long end = SystemClock.uptimeMillis() + 2500; int s = 1; while (s == 1 && SystemClock.uptimeMillis() < end) { s = get16(0xD209); if (s == 1) { pause(15); if (live) frame(); } } result = s == 2 ? 1 : s == 3 ? 0 : 2; } catch (Code e) { result = 2; } finally { press(off); }
        } catch (Code e) { lastErr = e.getMessage(); result = 0; } finally { if (!rolling) giveBack(); out.focused(result); }
    }
    private boolean rolling;
    private void movieNow(boolean on) throws IOException {
        try { if (ops.contains(START_MOVIE) && ops.contains(STOP_MOVIE)) cmd(on ? START_MOVIE : STOP_MOVIE); else press(on ? 0x800 : 0x80); rolling = on; if (!on) giveBack(); out.movie(on, true); }
        catch (Code e) { lastErr = "movie " + e.getMessage(); if (on) giveBack(); else rolling = false; out.movie(on, false); }
    }

    /* ---------- the live picture ---------- */
    private void startLive() throws IOException { try { set16(0xD174, 1); } catch (Code ignored) { } for (int i = 0; ; i++) { liveTx = tx; try { cmd(0x101C, 0, 0); live = true; return; } catch (Code e) { lastErr = "live " + e.getMessage(); if (i == 4) return; pause(100); } } }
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
            int bat = 0, turn = 0; long full = 0, look = 0; Map<Integer, String> exp = new HashMap<>(); out.state(true, this, 0);
            while (run) {
                int w = want; if (w != 0) { want = 0; movieNow(w == 1); }
                float[] t = tap; if (t != null) { tap = null; focusNow(t); }
                if (live) frame(); else pause(40); long now = SystemClock.uptimeMillis();
                if (now - look > 60) { look = now; for (int k = 0; k < EXPOSURE.length; k++) { int p = EXPOSURE[turn++ % EXPOSURE.length]; if (!props.contains(p)) continue; try { String v = hex(cmd(0x1015, p)), o = exp.put(p, v); vals.put(p, v); if (o != null && !o.equals(v)) out.exposureChanged(); } catch (Code x) { props.remove(p); } break; } }      // one at a time, so the picture does not wait
                if (now - full > 20000 || full == 0) { full = now; if (props.contains(0xD36A)) try { byte[] v = cmd(0x1015, 0xD36A); vals.put(0xD36A, hex(v)); int n = battery(v); if (n != bat) { bat = n; out.state(true, this, bat); } } catch (Code x) { lastErr = x.getMessage(); } }
            }
        } catch (Exception e) { lastErr = String.valueOf(e.getMessage()); }
        finally { try { if (rolling) movieNow(false); if (live) cmd(0x1018, liveTx); giveBack(); cmd(0x1003); } catch (Exception ignored) { } c.close(); out.state(false, this, 0); }
    }
    boolean live() { return live; }
    String info() { StringBuilder s = new StringBuilder("Camera: " + model + (live ? ", live picture, " + frames + " frames" + (byStore ? " from the store" : "") : ", no live picture") + (movie ? ", can record from here" : ", no record command listed") + (focus ? ", can focus from here" : ", no focus command listed") + (area.isEmpty() ? "" : ", focus point " + area) + "\nCommands:"); for (int o : ops) s.append(String.format(" %04x", o)); s.append("\nActions:"); for (int o : actions) s.append(String.format(" %x", o)); s.append("\nSettings:"); Set<Integer> all = new TreeSet<>(props); synchronized (vals) { all.addAll(vals.keySet()); for (int p : all) { String v = vals.get(p); s.append(String.format(" %04x", p)); if (v != null) s.append('=').append(v); } } if (!lastErr.isEmpty()) s.append("\nCamera message: ").append(lastErr); return s.toString(); }
}
