package com.eigervisuals.monitor;
import java.util.Arrays;
/** Learns two things for peaking from scattered points of the picture: how strong its noise is, in the dark and in the bright parts, and how sharp its sharpest edges are. */
final class Peaks {
    static final int W = 160, H = 100;
    /** strict, normal, loose: least sharpness, part of the sharpest edge, distance from the noise */
    private static final float[][] MODE = {{.62f, .86f, 3}, {.52f, .76f, 2.5f}, {.40f, .60f, 2.1f}};
    final float[] noise = new float[8]; private float top; private boolean known;
    { reset(); }
    void reset() { Arrays.fill(noise, .012f); top = .8f; known = false; }
    float limit(int mode) { return Math.max(MODE[mode][0], top * MODE[mode][1]); }
    float above(int mode) { return MODE[mode][2]; }
    /** RGBA of the marks: G edge strength (eight times), B sharpness (.8 times) where there is a real edge, A brightness */
    void push(byte[] c, int count) {
        int[][] h = new int[8][256]; int[] n = new int[8], all = new int[256], r = new int[256]; int edges = 0;
        for (int i = 0; i < count; i++) { int g = c[i * 4 + 1] & 255, s = c[i * 4 + 2] & 255, b = (c[i * 4 + 3] & 255) >> 5; h[b][g]++; n[b]++; all[g]++; if (s > 0) { r[s]++; edges++; } }
        float[] now = new float[8]; int last = -1;
        for (int b = 0; b < 8; b++) { if (n[b] < 60) continue; now[b] = Math.min(.034f, at(h[b], n[b], .3f) / 255f / 8); for (int j = last + 1; j < b; j++) now[j] = last < 0 ? now[b] : now[last] + (now[b] - now[last]) * (j - last) / (b - last); last = b; }
        if (last < 0) Arrays.fill(now, Math.min(.034f, at(all, count, .3f) / 255f / 8)); else for (int j = last + 1; j < 8; j++) now[j] = now[last];
        float t = edges < 12 ? 0 : Math.min(1, at(r, edges, .9f) / 255f / .8f), k = known ? .3f : 1; known = true;
        for (int b = 0; b < 8; b++) noise[b] += (now[b] - noise[b]) * k; top += (t - top) * k;
    }
    private static int at(int[] h, int n, float p) { int s = 0, t = (int) (n * p); for (int i = 0; i < 256; i++) { s += h[i]; if (s > t) return i; } return 255; }
}
