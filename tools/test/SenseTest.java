package com.eigervisuals.monitor;
import java.io.*; import java.nio.file.*; import java.util.*;
public class SenseTest {
    public static void main(String[] a) throws Exception {
        File[] fs = new File(a[0]).listFiles((d, n) -> n.endsWith(".raw")); Arrays.sort(fs); int bad = 0;
        for (int step : new int[]{1, 2}) for (File f : fs) {
            byte[] b = Files.readAllBytes(f.toPath()); int n = b.length / (AutoSense.N * 4); AutoSense s = new AutoSense(); StringBuilder o = new StringBuilder(); int foc = 0, exp = 0, zoom = 0, first = -1;
            for (int i = 0; i < n; i += step) { int r = s.push(Arrays.copyOfRange(b, i * AutoSense.N * 4, (i + 1) * AutoSense.N * 4), i * 1000L / 30); o.append(".FEZ".charAt(r)); if (r == 1) foc++; if (r == 2) exp++; if (r == 3) zoom++; if (r != 0 && first < 0) first = i; if (a.length > 1) System.out.printf("   %d med %.0f spread %.0f move %.1f det %.2f tiles %d changed %d moved %d%n", i, s.dbgMed, s.dbgSpread, s.dbgMove, s.dbgDetail, s.dbgTiles, s.dbgChanged, s.dbgMoved); }
            char k = f.getName().charAt(0); boolean ok = k == 'F' ? foc > 0 && exp == 0 : k == 'E' ? exp > 0 && foc == 0 : k == 'Z' ? zoom > 0 : foc + exp + zoom == 0; if (step > 1 && k != 'N') ok = foc + exp + zoom > 0; if (!ok) bad++;
            System.out.printf("%-4s %-28s every %d  noticed after %s  %s%n", ok ? "ok" : "BAD", f.getName(), step, first < 0 ? "-" : first * 1000 / 30 - 600 + " ms", step > 1 ? "" : o);
        }
        System.exit(bad == 0 ? 0 : 1);
    }
}
