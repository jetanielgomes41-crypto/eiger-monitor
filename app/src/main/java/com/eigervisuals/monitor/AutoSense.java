package com.eigervisuals.monitor;
import java.util.Arrays;
/**
 * Notices from the picture alone that somebody is turning the focus ring or changing the exposure.
 * It compares a 160 x 90 picture with earlier ones.
 *  - Exposure: every part of the picture gets brighter or darker by the same amount.
 *  - Focus: detail, from fine to coarse, grows or fades in most of the picture at once, while every part keeps its brightness.
 *    The coarse part also sees a pull that begins or ends very soft, where there is no fine detail at all.
 * A person walking through, a pan or a shaky hand changes the picture unevenly, and is ignored.
 * Input: RGBA bytes, R brightness, G fine detail, B brightest channel.
 */
final class AutoSense {
    static final int W = 160, H = 90, N = W * H, NONE = 0, FOCUS = 1, EXPOSURE = 2, ZOOM = 3, STILL_FOCUS = 4, STILL_EXPOSURE = 5, BW = 20, BH = 15, TW = W / BW, TH = H / BH, R = 34;
    private final byte[][] ring = new byte[R][];
    private final long[] at = new long[R];
    private int n, focusHits, expHits, slowHits, fastExp, zoomHits, run, trail;
    private long quietUntil;
    float clip = .97f; private float top;
    /** the last measurements, shown in the technical information */
    volatile float dbgAgree, dbgMed, dbgSpread, dbgMove, dbgDetail;

    void reset() { n = 0; focusHits = expHits = slowHits = fastExp = zoomHits = run = trail = 0; lastSign = -9999; top = 0; clip = .97f; }

    /* what is kept of every picture: detail in five sizes and the brightness, for each part of the picture */
    private static final int[] SIZE = {1, 2, 4, 8}; private static final int BANDS = 5, TILES = TW * TH; private final float[][][] band = new float[R][BANDS][TILES]; private final float[][] mean = new float[R][TILES];
    private void measure(byte[] c, int slot) {
        float f = floor(c); float[][] o = band[slot]; for (float[] q : o) Arrays.fill(q, 0); Arrays.fill(mean[slot], 0);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) { int i = (y * W + x) * 4, t = y / BH * TW + x / BW, p = c[i] & 255; mean[slot][t] += p; o[0][t] += Math.max(0, (c[i + 1] & 255) - f);
            for (int b = 0; b < 4; b++) { int d = SIZE[b], l = x < d ? d - x : x - d, r = x + d >= W ? 2 * W - 2 - x - d : x + d, u = y < d ? d - y : y - d, v = y + d >= H ? 2 * H - 2 - y - d : y + d; o[b + 1][t] += Math.abs(4 * p - (c[(y * W + l) * 4] & 255) - (c[(y * W + r) * 4] & 255) - (c[(u * W + x) * 4] & 255) - (c[(v * W + x) * 4] & 255)); } }
        float k = 1f / (BW * BH); for (float[] q : o) for (int t = 0; t < TILES; t++) q[t] *= k; for (int t = 0; t < TILES; t++) mean[slot][t] *= k;
    }
    /** how far back, and from which change on it counts: coarse detail, fine detail. The second set only answers "is it still going on". */
    private static final int[] BACK = {110, 240, 480, 800}; private static final float[] COARSE = {.034f, .04f, .046f, .054f}, FINE = {.30f, .34f, .40f, .46f}, TRADE = {.22f, .24f, .28f, .32f}, COARSE2 = {.026f, .022f, .026f, .032f}, FINE2 = {.25f, .22f, .26f, .30f};
    private final float[] tmp = new float[TILES]; private boolean sure, rack; private long lastSign = -9999;
    /** 2 focus is changing, 1 it probably still is, 0 no */
    private int focusing(int slot, long ms) {
        int best = 0; float show = 0; sure = rack = false;
        for (int k = 0; k < BACK.length; k++) {
            int o = older(ms, BACK[k]); if (o < 0) break;
            for (int t = 0; t < TILES; t++) tmp[t] = mean[slot][t] - mean[o][t]; float mid = median(tmp, TILES), move = 0; for (int t = 0; t < TILES; t++) move += Math.abs(mean[slot][t] - mean[o][t] - mid); move /= TILES;
            if (Math.abs(mid) > 2.6f || move > 2.6f) continue;      // the light changed, or the camera or somebody moved
            float a = 0, fine = 0, trade = 0; int n = 0; float[] m = new float[BANDS];
            for (int b = 0; b < BANDS; b++) { n = 0; float e = b == 0 ? 1.2f : 3; for (int t = 0; t < TILES; t++) { float p = band[slot][b][t], q = band[o][b][t]; if (Math.max(p, q) > e) tmp[n++] = (float) Math.log((p + e) / (q + e)); } m[b] = n >= 5 ? median(tmp, n) : 0; if (b < 2 && n >= 9) { int up = 0, down = 0; float lim = b == 0 ? TRADE[k] : TRADE[k] * .3f; for (int t = 0; t < n; t++) if (tmp[t] > lim) up++; else if (tmp[t] < -lim) down++; if (up >= n * .14f && down >= n * .14f) trade = Math.max(trade, (up + down) / (float) n); } }
            fine = Math.abs(m[0]); for (int b = 1; b < 4; b++) if (m[b] * m[b == 1 ? 2 : b - 1] > 0) a = Math.max(a, Math.min(Math.abs(m[b]), 3 * Math.abs(m[b == 1 ? 2 : b - 1])));      // two sizes next to each other must agree
            if (Math.abs(a) + fine > show) { show = a + fine; dbgMove = move; dbgDetail = show; }
            float need = move < .8f ? 1 : move < 1.1f ? 1.5f : 2.2f;      // the more the picture moves, the clearer the sign must be
            if (move < 1.6f && Math.abs(mid) < 1.8f && (a > COARSE[k] * need || fine > FINE[k] * need)) return 2; if (move < .8f && trade > .36f) rack = true;      // one part goes soft while another gets sharp, and the two cancel out in the middle value
            if (a > COARSE2[k] || fine > FINE2[k]) { best = 1; if (move < .7f) sure = true; }
        }
        return best;
    }
    private static float median(float[] v, int n) { float[] c = Arrays.copyOf(v, n); Arrays.sort(c); return n == 0 ? 0 : (c[n / 2] + c[(n - 1) / 2]) / 2; }
    private int older(long ms, long min) { for (int k = 1; k < Math.min(n, R); k++) { int i = (n - 1 - k) % R; if (ms - at[i] >= min) return ms - at[i] < min * 2 + 120 ? i : -1; } return -1; }

    int push(byte[] rgba, long ms) {
        int slot = n % R; byte[] cur = ring[slot]; if (cur == null) cur = ring[slot] = new byte[N * 4];
        System.arraycopy(rgba, 0, cur, 0, N * 4); at[slot] = ms; n++; measure(cur, slot);
        clipLevel(cur);
        if (slow(cur, ms)) { if (++slowHits >= 3) { quietUntil = ms + 500; return EXPOSURE; } } else slowHits = 0;
        // exposure twice: against a tenth of a second ago, to be quick, and against a quarter, for gentle changes
        byte[] near = before(ms, 90, 220), far = before(ms, 230, 900); int r = NONE;
        if (near != null) { if (look(cur, near, true)) { if (++fastExp >= (Math.abs(dbgMed) >= 7 ? 1 : 2)) r = EXPOSURE; } else fastExp = 0; }
        if (r == NONE && far != null) { boolean k = look(cur, far, false); expHits = k ? expHits + 1 : 0; if (expHits >= 2) r = EXPOSURE; boolean ex = !k && Math.abs(dbgMed) >= 2 && dbgSpread <= 5 && dbgAgree > .7f;
            if (r == NONE && !k && zoomed(cur, far)) { if (++zoomHits >= 3) r = ZOOM; } else zoomHits = 0; if (r == NONE && ex) r = STILL_EXPOSURE; }
        if (r == EXPOSURE) { quietUntil = ms + 500; focusHits = 0; return r; }      // changing the exposure also changes detail, so focus waits
        if (r == ZOOM || fastExp > 0 || expHits > 0 || slowHits > 0) return r;
        int f = ms > quietUntil ? focusing(slot, ms) : 0; if (f == 2) lastSign = ms; else if (f == 0 && rack && ms - lastSign < 2200) { focusHits = run = 0; return STILL_FOCUS; }      // the middle of a rack: it bridges a pull that is under way, a person who talks looks a little like it
        focusHits = f == 2 ? focusHits + 1 : 0; run = f == 2 || f > 0 && sure ? run + 1 : 0; trail = (trail << 1 | (f > 0 ? 1 : 0)) & 255;
        return focusHits >= 2 || run >= 5 ? FOCUS : f > 0 && Integer.bitCount(trail) >= 3 ? STILL_FOCUS : r;      // one stray sign means nothing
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

    /** exposure: the same shift over the whole picture, in every region */
    private boolean look(byte[] cur, byte[] old, boolean quick) {
        int hi = (int) ((clip - .03f) * 255);
        int[] hist = new int[511]; int used = 0;
        for (int i = 0; i < N; i++) { int a = cur[i * 4] & 255, b = old[i * 4] & 255; if ((a < 14 && b < 14) || a > hi || b > hi) continue; hist[a - b + 255]++; used++; }
        if (used < N / 6) { dbgMed = 0; return false; }
        int med = pct(hist, used, .5f) - 255, q1 = pct(hist, used, .2f) - 255, q9 = pct(hist, used, .8f) - 255;
        int agree = 0, regions = 0;
        for (int ty = 0; ty < TH; ty++) for (int tx = 0; tx < TW; tx++) {
            double a = 0, b = 0; int c = 0;
            for (int y = ty * BH; y < ty * BH + BH; y++) for (int x = tx * BW; x < tx * BW + BW; x++) { int i = (y * W + x) * 4, p = cur[i] & 255, o = old[i] & 255; if (p > hi || o > hi) continue; a += p; b += o; c++; }
            if (c < BW * BH / 3) continue; a /= c; b /= c;
            if (a > 16 || b > 16) { regions++; if (Math.abs(a - b - med) <= Math.max(2.5, Math.abs(med) * .4)) agree++; }
        }
        dbgMed = med; dbgSpread = q9 - q1; dbgAgree = regions == 0 ? 0 : (float) agree / regions;
        return Math.abs(med) >= 4 && q9 - q1 <= Math.max(5, Math.abs(med) * .9) && agree >= regions * (quick ? .8 : .74);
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
