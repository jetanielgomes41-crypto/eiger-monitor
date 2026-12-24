package com.eigervisuals.monitor;
import java.nio.*; import java.util.*;
/** A stand-in for a Fujifilm camera in tether mode, following the public protocol notes. It checks the order and the content of what the app sends. */
public class PtpTest {
    static int bad; static void ok(boolean b, String s) { System.out.println((b ? "ok   " : "BAD  ") + s); if (!b) bad++; }
    static final byte[] JPG = new byte[40000]; static { JPG[0] = (byte) 0xFF; JPG[1] = (byte) 0xD8; }
    static class Cam implements Ptp.Link {
        final ArrayDeque<byte[]> q = new ArrayDeque<>(); final List<String> log = Collections.synchronizedList(new ArrayList<>()); int action = 0x304, priority = 1, af = 0, pending, pendingP; boolean live, closed, pcOnly, store, newer; volatile String area = "0,0,3"; volatile int iso = 800;
        void rsp(int code) { ByteBuffer b = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN); b.putInt(12).putShort((short) 3).putShort((short) code).putInt(0); q.add(b.array()); }
        void data(byte[] d) { ByteBuffer b = ByteBuffer.allocate(12 + d.length).order(ByteOrder.LITTLE_ENDIAN); b.putInt(12 + d.length).putShort((short) 2).putShort((short) 0).putInt(0).put(d); byte[] a = b.array(); for (int i = 0; i < a.length; i += 16384) q.add(Arrays.copyOfRange(a, i, Math.min(a.length, i + 16384))); rsp(0x2001); }
        static void a(ByteBuffer b, int... v) { b.putInt(v.length); for (int x : v) b.putShort((short) x); }
        public boolean open() { return true; } public void close() { closed = true; }
        public int receive(byte[] b, int ms) { byte[] a = q.poll(); if (a == null) return -1; System.arraycopy(a, 0, b, 0, a.length); return a.length; }
        public int send(byte[] m, int n) {
            ByteBuffer b = ByteBuffer.wrap(m, 0, n).order(ByteOrder.LITTLE_ENDIAN); int len = b.getInt(), type = b.getShort(), op = b.getShort() & 0xffff; b.getInt();
            if (type == 2) { int p = pendingP; if (p == 0xD208) { action = b.getShort() & 0xffff; rsp(0x2001); } else if (p == 0xD207) { priority = b.getShort(); log.add("priority " + priority); rsp(0x2001); } else if (p == 0xD395) { area = Ptp.str(b); log.add("area " + area); rsp(0x2001); } else rsp(0x2001); return n; }
            int[] p = new int[(len - 12) / 4]; for (int i = 0; i < p.length; i++) p[i] = b.getInt();
            switch (op) {
                case 0x1002: case 0x1003: log.add(op == 0x1003 ? "close" : "open"); rsp(0x2001); break;
                case 0x1001: { ByteBuffer d = ByteBuffer.allocate(600).order(ByteOrder.LITTLE_ENDIAN); d.putShort((short) 100).putInt(6).putShort((short) 1).put(Ptp.str("fujifilm.co.jp: 1.0;")).putShort((short) 0); a(d, 0x1001, 0x1002, 0x1014, 0x1015, 0x1016, 0x100E, 0x101C); a(d); a(d, 0x500A, 0x500F, 0xD207, 0xD208, 0xD209, 0xD36A); a(d); a(d); d.put(Ptp.str("FUJIFILM")).put(Ptp.str("X-T3")).put(Ptp.str("1")).put(Ptp.str("2")); data(Arrays.copyOf(d.array(), d.position())); break; }
                case 0x1014: { ByteBuffer d = ByteBuffer.allocate(300).order(ByteOrder.LITTLE_ENDIAN); if (p[0] == 0xD208) { int[] v = {0x104, 0x200, 4, 0x304, 0x500, 0xc, 0xa000, 6, 0x9000, 2, 0x9100, 1, 0x9300, 5, newer ? 0x800 : 0x804, 0x80}; d.putShort((short) 0xD208).putShort((short) 4).put((byte) 1).putShort((short) 0x304).putShort((short) action).put((byte) 2).putShort((short) v.length); for (int x : v) d.putShort((short) x); } else { d.putShort((short) 0xD395).putShort((short) -1).put((byte) 1).put(Ptp.str("0,0,3")).put(Ptp.str(area)).put((byte) 1).put(Ptp.str("-6,-4,1")).put(Ptp.str("6,4,6")).put(Ptp.str("1,1,1")); } data(Arrays.copyOf(d.array(), d.position())); break; }
                case 0x1015: { int v; switch (p[0]) { case 0x500A: v = 0x8001; break; case 0x500F: v = iso; break; case 0xD207: v = priority; break; case 0xD209: v = af; if (af == 1) af = 2; break; case 0xD36A: data(Ptp.str("85,0,0")); return n; default: rsp(0x200A); return n; } data(new byte[]{(byte) v, (byte) (v >> 8)}); break; }
                case 0x1016: pendingP = p[0]; break;
                case 0x100E: if (pcOnly && priority == 1) { rsp(0x200F); break; } log.add(String.format("press %x", action)); if (action == 0x9300) af = 1; rsp(0x2001); break;
                case 0x101C: live = true; log.add("live"); rsp(0x2001); break; case 0x1018: live = false; log.add("live off"); rsp(0x2001); break;
                case 0x1007: { ByteBuffer d = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN); d.putInt(2).putInt(77).putInt(78); data(d.array()); break; }
                case 0x1008: rsp(store ? 0x2009 : 0x2001); break; case 0x1009: data(JPG); break; case 0x100B: rsp(0x2001); break;
                default: rsp(0x2005);
            } return n;
        }
    }
    static class O implements Ptp.Out { volatile int pics, exp, foc = -1, bat; volatile String mov = ""; volatile boolean on; public void state(boolean o, Ptp p, int b) { on = o; if (b > 0) bat = b; } public void exposureChanged() { exp++; } public void picture(byte[] j) { if (j.length == JPG.length) pics++; } public void focused(int r) { foc = r; } public void movie(boolean o, boolean k) { mov += (o ? "on" : "off") + (k ? "+" : "-"); } }
    static void till(java.util.function.BooleanSupplier b) throws Exception { for (int i = 0; i < 400 && !b.getAsBoolean(); i++) Thread.sleep(15); }
    public static void main(String[] x) throws Exception {
        Cam c = new Cam(); O o = new O(); Ptp p = new Ptp(c, o, true); p.start(); till(() -> o.pics > 20 && o.bat > 0);
        ok(o.on && p.live() && o.pics > 20, "live picture from the camera, " + o.pics); ok(o.bat == 85, "battery"); ok(p.focus && !p.movie, "an X-T3 list: focus yes, movie not offered (0804 is not a movie command)");
        ok(p.focusAt(.99f, .02f), "tap accepted"); till(() -> o.foc >= 0); ok(o.foc == 1 && c.log.contains("area 6,4,3"), "top right is 6,4 and the size stays, " + c.log); int i = c.log.indexOf("press 9300"); ok(i > 0 && c.log.indexOf("press 5") > i, "focus on, then off");
        o.foc = -1; p.focusAt(.5f, .5f); till(() -> o.foc >= 0); ok(c.log.contains("area 0,0,3"), "the middle is 0,0"); ok(!c.log.toString().contains("priority"), "control stays with the camera when nothing is refused");
        int e = o.exp; c.iso = 1600; till(() -> o.exp > e); ok(o.exp > e, "a changed ISO is noticed"); int f = o.pics; till(() -> o.pics > f + 5); ok(o.pics > f + 5, "and the picture goes on");
        p.end(); p.join(3000); ok(c.closed && !o.on && !c.live && c.log.get(c.log.size() - 1).equals("close"), "everything is closed at the end");
        Cam d = new Cam(); d.pcOnly = d.newer = d.store = true; O u = new O(); Ptp q = new Ptp(d, u, true); q.start(); till(() -> u.pics > 3); ok(u.pics > 3, "a camera that keeps its pictures in the store"); ok(q.movie, "movie offered");
        q.record(true); till(() -> !u.mov.isEmpty()); ok(u.mov.equals("on+") && d.log.contains("press 800") && d.priority == 2, "movie starts, control taken because the camera asked for it");
        q.focusAt(.1f, .9f); till(() -> u.foc >= 0); ok(u.foc == 1 && d.priority == 2, "focus while recording"); q.record(false); till(() -> u.mov.length() > 3); ok(u.mov.equals("on+off+") && d.priority == 1, "movie stops, control goes back");
        q.record(true); till(() -> u.mov.endsWith("on+")); q.end(); q.join(3000); ok(d.log.contains("press 80") && d.priority == 1 && d.log.get(d.log.size() - 1).equals("close"), "leaving stops the movie and gives control back");
        System.exit(bad);
    }
}
