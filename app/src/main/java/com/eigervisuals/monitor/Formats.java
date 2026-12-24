package com.eigervisuals.monitor;
import java.util.*;
/** Picks the best picture the adapter offers: uncompressed 1080p first, then compressed 1080p, then smaller sizes. */
final class Formats {
    static final class F {
        final String cc; final int code, w, h, fps;
        F(String cc, int code, int w, int h, int fps) { this.cc = cc; this.code = code; this.w = w; this.h = h; this.fps = fps; }
        @Override public String toString() { return cc + " " + w + "x" + h + " " + fps + " fps"; }
    }
    static int code(String cc) { switch (cc) { case "YUY2": case "YUYV": return 0; case "NV12": return 1; case "MJPG": return 2; case "UYVY": return 3; default: return -1; } }
    static List<F> parse(String s) {
        List<F> l = new ArrayList<>();
        for (String x : s.split(";")) {
            String[] p = x.trim().split(" ");
            if (p.length != 4 || code(p[0]) < 0) continue;
            try { l.add(new F(p[0], code(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]))); } catch (NumberFormatException ignored) { }
        }
        return l;
    }
    static double score(F f) {
        if (f.w < 640 || f.h < 360 || f.w > 3840) return -1;
        double px = f.w == 1920 && f.h == 1080 ? 100 : f.w > 1920 ? 60 : f.w == 1280 && f.h == 720 ? 55 : 20 + f.w / 100.;
        double fps = f.fps >= 48 && f.fps <= 61 ? 40 : f.fps > 61 ? 30 : f.fps >= 24 ? 24 : f.fps - 20;   // under 24 the picture lags too much
        double raw = f.code == 2 ? 0 : 30;
        double wide = Math.abs(f.w / (double) f.h - 16 / 9.) < .02 ? 10 : 0;
        return px + fps + raw + wide + (f.fps == 60 ? 2 : 0);
    }
    /** Best first. The next ones are tried if the first gives no picture. */
    static List<F> ranked(String s) {
        List<F> l = parse(s);
        for (Iterator<F> i = l.iterator(); i.hasNext(); ) if (score(i.next()) < 0) i.remove();
        Collections.sort(l, (a, b) -> Double.compare(score(b), score(a)));
        return l;
    }
}
