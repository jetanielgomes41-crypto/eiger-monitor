package com.eigervisuals.monitor;
import java.io.*;
import java.nio.*;
/** Reads .cube files, 3D and 1D. */
final class Cube {
    int n; ByteBuffer rgb;      // n x n x n x RGB, 8 bit... stored as 16 bit half floats to keep skies smooth
    static Cube read(InputStream in) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8")); String s; int n3 = 0, n1 = 0, k = 0; float[] v = null, lo = {0, 0, 0}, hi = {1, 1, 1};
        while ((s = r.readLine()) != null) {
            s = s.replace("\uFEFF", "").trim(); if (s.isEmpty() || s.charAt(0) == '#') continue; String[] p = s.split("\\s+"); String u = p[0].toUpperCase(java.util.Locale.ROOT);
            try {
                if (u.equals("LUT_3D_SIZE")) { n3 = Integer.parseInt(p[1]); if (n3 < 2 || n3 > 129) throw new IOException("size"); v = new float[n3 * n3 * n3 * 3]; k = 0; }
                else if (u.equals("LUT_1D_SIZE")) { n1 = Integer.parseInt(p[1]); if (n1 < 2 || n1 > 65536) throw new IOException("size"); v = new float[n1 * 3]; k = 0; }
                else if (u.equals("DOMAIN_MIN")) for (int i = 0; i < 3; i++) lo[i] = Float.parseFloat(p[i + 1]);
                else if (u.equals("DOMAIN_MAX")) for (int i = 0; i < 3; i++) hi[i] = Float.parseFloat(p[i + 1]);
                else if (u.equals("LUT_3D_INPUT_RANGE") || u.equals("LUT_1D_INPUT_RANGE")) { for (int i = 0; i < 3; i++) { lo[i] = Float.parseFloat(p[1]); hi[i] = Float.parseFloat(p[2]); } }
                else if (Character.isLetter(u.charAt(0))) continue;
                else { if (v == null || p.length < 3) throw new IOException("data"); if (k + 3 <= v.length) { v[k] = Float.parseFloat(p[0]); v[k + 1] = Float.parseFloat(p[1]); v[k + 2] = Float.parseFloat(p[2]); } k += 3; }
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) { throw new IOException("line: " + s); }
        }
        if (v == null || k != v.length) throw new IOException("incomplete");
        Cube c = new Cube(); int n = c.n = n3 > 0 ? Math.min(n3, 65) : 33;
        ByteBuffer b = ByteBuffer.allocateDirect(n * n * n * 6).order(ByteOrder.nativeOrder());
        for (int z = 0; z < n; z++) for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) for (int ch = 0; ch < 3; ch++) {
            int[] g = {x, y, z}; float o;
            if (n3 > 0) {
                float[] f = new float[3]; for (int i = 0; i < 3; i++) f[i] = Math.max(0, Math.min(1, (g[i] / (n - 1f) - lo[i]) / Math.max(1e-6f, hi[i] - lo[i]))) * (n3 - 1);
                o = tri(v, n3, f, ch);
            } else { float f = Math.max(0, Math.min(1, (g[ch] / (n - 1f) - lo[ch]) / Math.max(1e-6f, hi[ch] - lo[ch]))) * (n1 - 1); int i = Math.min(n1 - 2, (int) f); o = v[i * 3 + ch] + (v[(i + 1) * 3 + ch] - v[i * 3 + ch]) * (f - i); }
            b.putShort(half(Math.max(0, Math.min(1, o))));
        }
        b.flip(); c.rgb = b; return c;
    }
    private static float tri(float[] v, int n, float[] f, int ch) {
        int x = Math.min(n - 2, (int) f[0]), y = Math.min(n - 2, (int) f[1]), z = Math.min(n - 2, (int) f[2]); float a = f[0] - x, b = f[1] - y, c = f[2] - z, s = 0;
        for (int i = 0; i < 8; i++) { float w = ((i & 1) == 1 ? a : 1 - a) * ((i & 2) == 2 ? b : 1 - b) * ((i & 4) == 4 ? c : 1 - c); if (w > 0) s += w * v[(((z + (i >> 2)) * n + y + ((i >> 1) & 1)) * n + x + (i & 1)) * 3 + ch]; }
        return s;
    }
    static short half(float f) {
        int b = Float.floatToIntBits(f), e = ((b >> 23) & 255) - 112, m = b & 0x7fffff;
        if (e <= 0) { if (e < -10) return 0; m |= 0x800000; return (short) ((m >> (14 - e)) + ((m >> (13 - e)) & 1)); }
        return (short) (((e << 10) | (m >> 13)) + ((m >> 12) & 1));
    }
}
