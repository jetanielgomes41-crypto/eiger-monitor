package com.eigervisuals.monitor;
import android.hardware.usb.*;
import android.os.SystemClock;
import java.io.IOException;
import java.nio.*;
import java.util.*;
/**
 * Camera control over a second USB cable, for Fujifilm. Standard picture transfer protocol, plus the Fujifilm codes that the
 * open source projects libfuji and libgphoto2 documented. The app reads what the camera says it supports and only ever
 * sends "start movie" and "stop movie", and only when the camera lists those two commands itself.
 */
final class Ptp extends Thread {
    interface Out { void state(boolean on, String model, int battery, int fps); void exposureChanged(); }
    private static final int START_MOVIE = 0x9020, STOP_MOVIE = 0x9021;
    private static final int[] EXPOSURE = {0x5007, 0x500D, 0x500F, 0xD02A, 0xD02B, 0xD240, 0xD218, 0xD219};
    private final UsbDevice dev; private final UsbDeviceConnection c; private final Out out; private UsbInterface inf; private UsbEndpoint in, ep; private int tx; private volatile boolean run = true; private volatile int want = 0;
    private final Set<Integer> ops = new TreeSet<>(), props = new TreeSet<>(); String model = ""; private String lastErr = ""; private final Map<Integer, String> vals = new TreeMap<>();
    Ptp(UsbDevice d, UsbDeviceConnection c, Out o) { super("camera"); dev = d; this.c = c; out = o; }
    static UsbInterface find(UsbDevice d) { for (int i = 0; i < d.getInterfaceCount(); i++) if (d.getInterface(i).getInterfaceClass() == 6) return d.getInterface(i); return null; }
    boolean canRecord() { return ops.contains(START_MOVIE) && ops.contains(STOP_MOVIE); }
    void record(boolean on) { if (canRecord()) want = on ? 1 : 2; }
    void end() { run = false; interrupt(); }

    private byte[] cmd(int op, int... p) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(12 + p.length * 4).order(ByteOrder.LITTLE_ENDIAN); b.putInt(12 + p.length * 4).putShort((short) 1).putShort((short) op).putInt(tx++); for (int x : p) b.putInt(x);
        if (c.bulkTransfer(ep, b.array(), b.capacity(), 1500) != b.capacity()) throw new IOException("send"); byte[] data = new byte[0];
        for (int k = 0; k < 4; k++) {
            byte[] r = new byte[16384]; int n = c.bulkTransfer(in, r, r.length, 2500); if (n < 12) { if (n == 0) continue; throw new IOException("answer " + n); }
            ByteBuffer q = ByteBuffer.wrap(r, 0, n).order(ByteOrder.LITTLE_ENDIAN); int len = q.getInt(), type = q.getShort(), code = q.getShort() & 0xffff;
            if (type == 2) { if (len < 12 || len > 4 << 20) throw new IOException("length"); data = new byte[len - 12]; int have = Math.min(n - 12, data.length); System.arraycopy(r, 12, data, 0, have); while (have < data.length) { n = c.bulkTransfer(in, r, r.length, 2500); if (n <= 0) throw new IOException("short"); int t = Math.min(n, data.length - have); System.arraycopy(r, 0, data, have, t); have += t; } }
            else if (type == 3) { if (code != 0x2001 && !(op == 0x1002 && code == 0x201E)) throw new IOException(String.format("%04x -> %04x", op, code)); return data; }
        }
        throw new IOException("no answer");
    }
    static String str(ByteBuffer b) { int n = b.get() & 255; StringBuilder s = new StringBuilder(); for (int i = 0; i < n; i++) { char ch = b.getChar(); if (ch != 0) s.append(ch); } return s.toString(); }
    private static void arr(ByteBuffer b, Set<Integer> o) { int n = b.getInt(); if (n < 0 || n > 4000) throw new BufferUnderflowException(); for (int i = 0; i < n; i++) { int v = b.getShort() & 0xffff; if (o != null) o.add(v); } }
    static String device(byte[] d, Set<Integer> ops, Set<Integer> props) { ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); b.getShort(); b.getInt(); b.getShort(); str(b); b.getShort(); arr(b, ops); arr(b, null); arr(b, props); arr(b, null); arr(b, null); str(b); return str(b); }
    private static String hex(byte[] d) { StringBuilder s = new StringBuilder(); for (int i = 0; i < Math.min(d.length, 24); i++) s.append(String.format("%02x", d[i])); return s.toString(); }
    /** Fujifilm writes the battery as text such as "85,0,0" */
    static int battery(byte[] d) { try { String s = str(ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)); int v = Integer.parseInt(s.split(",")[0].trim()); return v >= 0 && v <= 100 ? v : 0; } catch (RuntimeException e) { return 0; } }

    @Override public void run() {
        try {
            inf = find(dev); if (inf == null || !c.claimInterface(inf, true)) throw new IOException("claim");
            for (int i = 0; i < inf.getEndpointCount(); i++) { UsbEndpoint e = inf.getEndpoint(i); if (e.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) { if (e.getDirection() == UsbConstants.USB_DIR_IN) in = e; else ep = e; } }
            if (in == null || ep == null) throw new IOException("endpoints");
            tx = 0; cmd(0x1002, 1); model = device(cmd(0x1001), ops, props); int bat = 0; long full = 0; String exp = null; out.state(true, model, 0, 0);
            while (run) {
                int w = want; if (w != 0) { want = 0; cmd(w == 1 ? START_MOVIE : STOP_MOVIE); }
                long t = SystemClock.uptimeMillis(); StringBuilder e = new StringBuilder();
                for (int p : EXPOSURE) if (props.contains(p)) try { String v = hex(cmd(0x1015, p)); vals.put(p, v); e.append(v).append(' '); } catch (IOException x) { lastErr = x.getMessage(); }
                if (exp != null && !exp.contentEquals(e)) out.exposureChanged(); exp = e.toString();
                if (t - full > 20000 || full == 0) { full = t; if (props.contains(0xD36A)) try { byte[] v = cmd(0x1015, 0xD36A); vals.put(0xD36A, hex(v)); int n = battery(v); if (n != bat) { bat = n; out.state(true, model, bat, 0); } } catch (IOException x) { lastErr = x.getMessage(); } }
                for (int i = 0; i < 5 && want == 0 && run; i++) Thread.sleep(50);
            }
            cmd(0x1003);
        } catch (InterruptedException e) { try { cmd(0x1003); } catch (Exception ignored) { } } catch (Exception e) { lastErr = String.valueOf(e.getMessage()); }
        finally { if (inf != null) c.releaseInterface(inf); c.close(); out.state(false, model, 0, 0); }
    }
    String info() { StringBuilder s = new StringBuilder("Camera: " + model + (canRecord() ? ", can record from here" : ", no record command listed") + "\nCommands:"); for (int o : ops) s.append(String.format(" %04x", o)); s.append("\nSettings:"); for (int p : props) { String v = vals.get(p); s.append(String.format(" %04x", p)); if (v != null) s.append('=').append(v); } if (!lastErr.isEmpty()) s.append("\nCamera message: ").append(lastErr); return s.toString(); }
}
