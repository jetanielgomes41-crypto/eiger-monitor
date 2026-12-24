package com.eigervisuals.monitor;
import java.io.*; import java.nio.file.*; import java.util.*;
public class SenseTest {
    public static void main(String[] a) throws Exception {
        File[] fs = new File(a[0]).listFiles((d, n) -> n.endsWith(".raw")); Arrays.sort(fs); int bad = 0; char k0;
        for (int step : new int[]{1, 2}) for (File f : fs) {
            k0 = f.getName().charAt(0); byte[] b = Files.readAllBytes(f.toPath()); int n = b.length / (AutoSense.N * 4); AutoSense s = new AutoSense(); StringBuilder o = new StringBuilder(); int foc = 0, exp = 0, zoom = 0, first = -1, gap = 0, last = 0;
            for (int i = 0; i < n; i += step) { int r = s.push(Arrays.copyOfRange(b, i * AutoSense.N * 4, (i + 1) * AutoSense.N * 4), i * 1000L / 30); o.append(".FEZfe".charAt(r)); if (r == 1) foc++; if (r == 2) exp++; if (r == 3) zoom++; if (r > 0 && r < 4) { if (first < 0) first = i; } if (first >= 0 && r > 0 && (r < 4 || i - last < 75)) { gap = Math.max(gap, i - last); last = i; } else if (first < 0) last = i; if (a.length > 1) System.out.printf("   %d med %.0f spread %.0f move %.1f det %.2f agree %.2f%n", i, s.dbgMed, s.dbgSpread, s.dbgMove, s.dbgDetail, s.dbgAgree); }
            char k = f.getName().charAt(0); long end = n - 18; if (k == 'P') gap = Math.max(gap, (int) end - 30 - last); boolean ok = k == 'F' ? foc > 0 && exp == 0 : k == 'E' ? exp > 0 && foc == 0 : k == 'Z' ? zoom > 0 : k == 'P' ? first > 0 && first < 80 && gap < 75 : k == 'Q' ? foc > 0 && last < 4 * 30 : foc + exp + zoom == 0; if (step > 1 && k != 'N' && k != 'Q' && k != 'P') ok = foc + exp + zoom > 0; if (!ok) bad++;
            System.out.printf("%-4s %-28s every %d  noticed after %s, longest pause %d ms, last at %d ms  %s%n", ok ? "ok" : "BAD", f.getName(), step, first < 0 ? "-" : first * 1000 / 30 - 600 + " ms", gap * 1000 / 30, last * 1000 / 30, step > 1 ? "" : o);
        }
        System.exit(bad == 0 ? 0 : 1);
    }
}
