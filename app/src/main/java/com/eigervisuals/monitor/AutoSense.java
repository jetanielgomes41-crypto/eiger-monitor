package com.eigervisuals.monitor;
/**
 * Notices from the picture alone that somebody is turning the focus ring or changing the exposure.
 * It compares a 160 x 90 picture with the one a third of a second earlier.
 *  - Exposure: every part of the picture gets brighter or darker by the same amount.
 *  - Focus: fine detail changes in many places while the picture itself stays where it is.
 * A person walking through, a pan or a shaky hand changes the picture unevenly, and is ignored.
 * Input: RGBA bytes, R brightness, G fine detail, B brightest channel.
 */
final class AutoSense {
    static final int W = 160, H = 90, N = W * H, NONE = 0, FOCUS = 1, EXPOSURE = 2, BW = 20, BH = 15, TW = W / BW, TH = H / BH, R = 14;
    private final byte[][] ring = new byte[R][];
    private final long[] at = new long[R];
    private int n, focusHits, expHits, slowHits;
    private long quietUntil;
    float clip = .97f; private float top;
    /** the last measurements, shown in the technical information */
    volatile int dbgTiles, dbgChanged, dbgMoved;
    volatile float dbgMed, dbgSpread, dbgMove, dbgDetail;

    void reset() { n = 0; focusHits = expHits = slowHits = 0; top = 0; clip = .97f; }

    int push(byte[] rgba, long ms) {
        byte[] cur = ring[n % R]; if (cur == null) cur = ring[n % R] = new byte[N * 4];
        System.arraycopy(rgba, 0, cur, 0, N * 4); at[n % R] = ms; n++;
        clipLevel(cur);
        byte[] old = null;
        for (int k = 1; k < Math.min(n, R); k++) { int i = (n - 1 - k) % R; long d = ms - at[i]; if (d >= 230) { if (d < 900) old = ring[i]; break; } }
        if (slow(cur, ms)) { if (++slowHits >= 3) { quietUntil = ms + 500; return EXPOSURE; } } else slowHits = 0;
        if (old == null) return NONE;
        int[] hist = new int[511]; int used = 0; int hi = (int) ((clip - .03f) * 255);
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
            if (Math.max(ga, gb) > 1.1) { tiles++; double r = (ga - gb) / Math.max(ga, gb); if (Math.abs(r) > .2) { changed++; if (r > 0) up++; } }
        }
        move /= Math.max(1, mt);
        double det = (newD - oldD) / Math.max(1, Math.max(newD, oldD));
        dbgMed = med; dbgSpread = q9 - q1; dbgMove = (float) move; dbgDetail = (float) det; dbgTiles = tiles; dbgChanged = changed; dbgMoved = moved;
        boolean exp = Math.abs(med) >= 4 && q9 - q1 <= Math.max(5, Math.abs(med) * .9) && agree >= regions * .74;
        boolean still = Math.abs(med) <= 2 && move < 2.6 && moved <= mt * .22;
        boolean foc = still && tiles >= 3 && changed >= Math.max(2, tiles * .4) && Math.abs(det) > .22;
        expHits = exp ? expHits + 1 : 0; focusHits = foc ? focusHits + 1 : 0;
        if (expHits >= 2) { quietUntil = ms + 500; return EXPOSURE; }     // changing the exposure also changes detail, so focus waits
        if (focusHits >= 2 && ms > quietUntil) return FOCUS;
        return NONE;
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
