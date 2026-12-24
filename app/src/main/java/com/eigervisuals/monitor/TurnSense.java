package com.eigervisuals.monitor;
/**
 * Notices from the picture alone that the camera was put on its side or upright again: after a movement the same scene is there,
 * but a quarter turned. It also notices a camera that sends a vertical picture by itself, with black at both sides.
 * Input: the same 160 x 90 measurements as AutoSense, R brightness.
 */
final class TurnSense {
    static final int G = 30, W = 160, H = 90;
    private final float[][] seen = new float[4][]; private final long[] seenAt = new long[4]; private int nSeen;
    private float[] last; private long lastAt, stillFrom, barFrom, noBarFrom; private boolean moved = true; boolean pillar, narrow;
    volatile float dbg0, dbgL, dbgR;

    void reset() { nSeen = 0; last = null; moved = true; pillar = false; barFrom = noBarFrom = 0; }

    /** 0 nothing, 1 the picture now needs a further quarter turn clockwise, 3 anticlockwise */
    int push(byte[] c, long ms) {
        bars(c, ms); if (narrow) { moved = true; last = null; return 0; }       // a camera that turns its own picture needs no help
        if (last != null && ms - lastAt < 240) return 0;
        float[] t = thumb(c); float[] p = last; last = t; long gap = ms - lastAt; lastAt = ms; if (p == null || gap > 1500) { stillFrom = ms; return 0; }
        float diff = 0; for (int i = 0; i < t.length; i++) diff += Math.abs(t[i] - p[i]); diff /= t.length;
        if (diff > 4.5f) { moved = true; stillFrom = ms; return 0; }
        if (ms - stillFrom < 450) return 0;
        int r = 0;
        if (moved) { moved = false; for (int k = 0; k < Math.min(nSeen, 4) && r == 0; k++) { int i = (nSeen - 1 - k) & 3; if (ms - seenAt[i] > 40000) break;
                float a = match(seen[i], t), b = match(seen[i], turned(t)), d = match(seen[i], turned(turned(turned(t)))); dbg0 = a; dbgR = b; dbgL = d;
                if (a > .6f && a > b + .1f && a > d + .1f) break;                         // the same view, not turned
                if (b > .66f && b > a + .2f && b > d + .12f) r = 1; else if (d > .66f && d > a + .2f && d > b + .12f) r = 3; }
            seen[nSeen % 4] = t; seenAt[nSeen % 4] = ms; nSeen++; if (r != 0) { seen[0] = t; seenAt[0] = ms; nSeen = 1; }
        } else if (nSeen > 0) { int i = (nSeen - 1) % 4; seen[i] = t; seenAt[i] = ms; }     // slow changes of light or focus are followed
        return r;
    }
    /** the square middle of the picture, 30 x 30 */
    private static float[] thumb(byte[] c) { float[] t = new float[G * G]; for (int y = 0; y < G; y++) for (int x = 0; x < G; x++) { int s = 0; for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) s += c[((y * 3 + j) * W + 35 + x * 3 + i) * 4] & 255; t[y * G + x] = s / 9f; } return t; }
    /** a quarter clockwise */
    private static float[] turned(float[] a) { float[] o = new float[G * G]; for (int y = 0; y < G; y++) for (int x = 0; x < G; x++) o[y * G + x] = a[(G - 1 - x) * G + y]; return o; }
    /** the best likeness of two pictures, -1 to 1, when one may have moved a little */
    static float match(float[] a, float[] b) {
        float best = -1;
        for (int dy = -8; dy <= 8; dy++) for (int dx = -8; dx <= 8; dx++) {
            double sa = 0, sb = 0, aa = 0, bb = 0, ab = 0; int n = 0;
            for (int y = Math.max(0, dy); y < Math.min(G, G + dy); y++) for (int x = Math.max(0, dx); x < Math.min(G, G + dx); x++) { float p = a[y * G + x], q = b[(y - dy) * G + x - dx]; sa += p; sb += q; aa += p * p; bb += q * q; ab += p * q; n++; }
            double va = aa / n - sa * sa / n / n, vb = bb / n - sb * sb / n / n; if (va < 20 || vb < 20) continue;      // too even to tell
            float r = (float) ((ab / n - sa * sb / n / n) / Math.sqrt(va * vb)) - .006f * (Math.abs(dx) + Math.abs(dy)); if (r > best) best = r;
        }
        return best;
    }
    /** Real shadows in log are never pure black, the bars a camera adds are. */
    private void bars(byte[] c, long ms) {
        int l = 0, r = 0; while (l < W / 2 && black(c, l)) l++; while (r < W / 2 && black(c, W - 1 - r)) r++;
        float a = (W - l - r) / 90f; boolean b = l < W / 2 - 4 && r < W / 2 - 4 && Math.abs(l - r) <= 3 && a < .82f;
        narrow = l > 12 && r > 12 && a < 1.2f && a > .1f;
        if (b) { noBarFrom = 0; if (barFrom == 0) barFrom = ms; if (ms - barFrom > 1200) pillar = true; } else { barFrom = 0; if (noBarFrom == 0) noBarFrom = ms; if (ms - noBarFrom > 800) pillar = false; }
    }
    private static boolean black(byte[] c, int x) { for (int y = 2; y < H - 2; y++) if ((c[(y * W + x) * 4] & 255) > 9) return false; return true; }
}
