package com.eigervisuals.monitor;
/**
 * Notices from the picture alone that somebody is turning the focus ring or changing the exposure.
 * It compares a 160 x 90 picture with earlier ones.
 *  - Exposure: every part of the picture gets brighter or darker by the same amount.
 *  - Focus: fine detail changes in many places while the picture itself stays where it is.
 * A person walking through, a pan or a shaky hand changes the picture unevenly, and is ignored.
 * Input: RGBA bytes, R brightness, G fine detail, B brightest channel.
 */
final class AutoSense {
    static final int W = 160, H = 90, N = W * H, NONE = 0, FOCUS = 1, EXPOSURE = 2, ZOOM = 3, BW = 20, BH = 15, TW = W / BW, TH = H / BH, R = 34;
    private final byte[][] ring = new byte[R][];
    private final long[] at = new long[R];
    private int n, focusHits, expHits, slowHits, fastExp, fastFoc, zoomHits;
    private long quietUntil;
    float clip = .97f; private float top;
    /** the last measurements, shown in the technical information */
    volatile int dbgTiles, dbgChanged, dbgMoved;
    volatile float dbgMed, dbgSpread, dbgMove, dbgDetail;

    void reset() { n = 0; focusHits = expHits = slowHits = fastExp = fastFoc = zoomHits = 0; top = 0; clip = .97f; }

    int push(byte[] rgba, long ms) {
        byte[] cur = ring[n % R]; if (cur == null) cur = ring[n % R] = new byte[N * 4];
        System.arraycopy(rgba, 0, cur, 0, N * 4); at[n % R] = ms; n++;
        clipLevel(cur);
        if (slow(cur, ms)) { if (++slowHits >= 3) { quietUntil = ms + 500; return EXPOSURE; } } else slowHits = 0;
        // twice: against an eighth of a second ago, to be quick, and against a quarter, for gentle changes
        byte[] near = before(ms, 110, 220), far = before(ms, 230, 900); int r = NONE;
        if (near != null) { int k = look(cur, near, true); if (k == EXPOSURE) { fastFoc = 0; if (++fastExp >= 2) r = EXPOSURE; } else if (k == FOCUS) { fastExp = 0; if (++fastFoc >= 3 && ms > quietUntil) r = FOCUS; } else fastExp = fastFoc = 0; }
        if (r != EXPOSURE && far != null) { int k = look(cur, far, false); expHits = k == EXPOSURE ? expHits + 1 : 0; focusHits = k == FOCUS ? focusHits + 1 : 0; if (expHits >= 2) r = EXPOSURE; else if (focusHits >= 2 && ms > quietUntil) r = FOCUS;
            if (r == NONE && k == NONE && zoomed(cur, far)) { if (++zoomHits >= 3) r = ZOOM; } else zoomHits = 0; }
        if (r == EXPOSURE) quietUntil = ms + 500;      // changing the exposure also changes detail, so focus waits
        return r;
    }
    private byte[] before(long ms, long min, long max) { for (int k = 1; k < Math.min(n, R); k++) { int i = (n - 1 - k) % R; long d = ms - at[i]; if (d >= min) return d < max ? ring[i] : null; } return null; }
    /** Turning the zoom: everything moves away from the middle or towards it. Compared at 80 x 45. */
    private boolean zoomed(byte[] cur, byte[] old) {
        for (int y = 0; y < 45; y++) for (int x = 0; x < 80; x++) { int i = (y * 2 * W + x * 2) * 4, q = W * 4; sm[0][y * 80 + x] = ((cur[i] & 255) + (cur[i + 4] & 255) + (cur[i + q] & 255) + (cur[i + q + 4] & 255)) / 4f; sm[1][y * 80 + x] = ((old[i] & 255) + (old[i + 4] & 255) + (old[i + q] & 255) + (old[i + q + 4] & 255)) / 4f; }
        float[] same = diff(1); if (same[4] < 1.6f) return false; float best = 9e9f; float[] b = null; for (float z : ZS) { float[] d = diff(z); if (d[4] < best) { best = d[4]; b = d; } }
        int ok = 0; for (int i = 0; i < 4; i++) if (b[i] < same[i] * .72f || same[i] < 1) ok++; return best < same[4] * .55f && ok == 4;
    }
    private static final float[] ZS = {.86f, .9f, .94f, .97f, 1.03f, 1.06f, 1.1f, 1.15f}; private final float[][] sm = new float[2][80 * 45];
    /** how different the pictures are when the old one is magnified z times: four corners and all */
    private float[] diff(float z) { float[] o = new float[5]; int[] c = new int[4]; for (int y = 4; y < 41; y++) for (int x = 6; x < 74; x++) { float u = 39.5f + (x - 39.5f) / z, v = 22 + (y - 22) / z; if (u < 0 || v < 0 || u >= 79 || v >= 44) continue; int a = (int) u, b = (int) v; float fu = u - a, fv = v - b; float[] m = sm[1]; int i = b * 80 + a; float w = (m[i] * (1 - fu) + m[i + 1] * fu) * (1 - fv) + (m[i + 80] * (1 - fu) + m[i + 81] * fu) * fv; int k = (y < 22 ? 0 : 2) + (x < 40 ? 0 : 1); o[k] += Math.abs(sm[0][y * 80 + x] - w); c[k]++; } float t = 0; int n = 0; for (int k = 0; k < 4; k++) { t += o[k]; n += c[k]; o[k] /= Math.max(1, c[k]); } o[4] = t / Math.max(1, n); return o; }

    private int look(byte[] cur, byte[] old, boolean quick) {
        int hi = (int) ((clip - .03f) * 255);
        int[] hist = new int[511]; int used = 0;
        for (int i = 0; i < N; i++) { int a = cur[i * 4] & 255, b = old[i * 4] & 255; if ((a < 14 && b < 14) || a > hi || b > hi) continue; hist[a - b + 255]++; used++; }
        if (used < N / 6) return NONE;
        int med = pct(hist, used, .5f) - 255, q1 = pct(hist, used, .2f) - 255, q9 = pct(hist, used, .8f) - 255;
        float fa = floor(cur), fb = floor(old);      // sensor noise looks like detail everywhere, so only what stands out above it counts
        // exposure: the same shift over the whole picture, in every region
        int agree = 0, regions = 0;
        double oldD = 0, newD = 0; int tiles = 0, changed = 0, up = 0; double move = 0; int moved = 0, mt = 0;
        for (int ty = 0; ty < TH; ty++) for (int tx = 0; tx < TW; tx++) {
            double a = 0, b = 0, ga = 0, gb = 0, ad = 0; int c = 0;
            for (int y = ty * BH; y < ty * BH + BH; y++) for (int x = tx * BW; x < tx * BW + BW; x++) {
                int i = (y * W + x) * 4, p = cur[i] & 255, o = old[i] & 255; if (p > hi || o > hi) continue;
                a += p; b += o; ga += Math.max(0, (cur[i + 1] & 255) - fa); gb += Math.max(0, (old[i + 1] & 255) - fb); ad += Math.abs(p - o - med); c++;
            }
            if (c < BW * BH / 3) continue;
            a /= c; b /= c; ga /= c; gb /= c; ad /= c;
            if (a > 16 || b > 16) { regions++; if (Math.abs(a - b - med) <= Math.max(2.5, Math.abs(med) * .4)) agree++; }
            mt++; move += ad; if (ad > 3.2) moved++;
            oldD += gb; newD += ga;
            if (Math.max(ga, gb) > 1.1) { tiles++; double r = (ga - gb) / Math.max(ga, gb); if (Math.abs(r) > (quick ? .14 : .2)) { changed++; if (r > 0) up++; } }
        }
        move /= Math.max(1, mt);
        double det = (newD - oldD) / Math.max(1, Math.max(newD, oldD));
        dbgMed = med; dbgSpread = q9 - q1; dbgMove = (float) move; dbgDetail = (float) det; dbgTiles = tiles; dbgChanged = changed; dbgMoved = moved;
        boolean exp = Math.abs(med) >= 4 && q9 - q1 <= Math.max(5, Math.abs(med) * .9) && agree >= regions * (quick ? .8 : .74);
        boolean still = Math.abs(med) <= 2 && move < (quick ? 2.2 : 2.6) && moved <= mt * (quick ? .1 : .22);
        boolean foc = still && tiles >= 3 && changed >= Math.max(2, tiles * (quick ? .34 : .4)) && Math.abs(det) > (quick ? .15 : .22);
        return exp ? EXPOSURE : foc ? FOCUS : NONE;
    }

    /** A dial turned slowly, such as a variable ND: the same shift everywhere, seen over a longer time. */
    private boolean slow(byte[] cur, long ms) {
        byte[] old = null; for (int k = 1; k < Math.min(n, R); k++) { int i = (n - 1 - k) % R; long d = ms - at[i]; if (d >= 650) { if (d < 1100) old = ring[i]; break; } }
        if (old == null) return false;
        int hi = (int) ((clip - .03f) * 255), used = 0; int[] h = new int[511];
        for (int i = 0; i < N; i++) { int a = cur[i * 4] & 255, b = old[i * 4] & 255; if ((a < 14 && b < 14) || a > hi || b > hi) continue; h[a - b + 255]++; used++; }
        if (used < N / 6) return false;
        int med = pct(h, used, .5f) - 255, q = pct(h, used, .85f) - pct(h, used, .15f);
        return Math.abs(med) >= 4 && Math.abs(med) <= 12 && q <= Math.max(3, Math.abs(med) * .6);
    }

    private static float floor(byte[] c) { int[] h = new int[256]; for (int i = 0; i < N; i++) h[c[i * 4 + 1] & 255]++; return pct(h, N, .45f) * 1.3f + 1.5f; }
    private static int pct(int[] h, int total, float p) { int t = (int) (total * p), s = 0; for (int i = 0; i < h.length; i++) { s += h[i]; if (s > t) return i; } return h.length - 1; }

    /** Cameras clip at different code values. Where a flat area sits exactly at the brightest value ever seen, that is the clipping level. */
    private void clipLevel(byte[] c) {
        int[] h = new int[256]; for (int i = 0; i < N; i++) h[c[i * 4 + 2] & 255]++;
        int mx = 255, sum = 0; while (mx > 0 && sum + h[mx] < N / 200) sum += h[mx--];      // half a percent of the picture is at least this bright
        if (mx / 255f < .6f) return;
        int near = 0; for (int v = Math.max(0, mx - 2); v <= Math.min(255, mx + 4); v++) near += h[v]; int below = 0; for (int v = Math.max(0, mx - 9); v < mx - 2; v++) below += h[v];
        if (near < N / 100 || near < below * 2) return;      // a flat plateau, not just something bright
        if (mx / 255f > top + .004f) top = mx / 255f;
        clip = Math.min(.97f, top - 2.2f / 255f);
    }
}
