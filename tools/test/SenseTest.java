package com.eigervisuals.monitor;
import java.io.*; import java.nio.file.*; import java.util.*;
public class SenseTest {
    public static void main(String[] a) throws Exception {
        File[] fs = new File(a[0]).listFiles((d, n) -> n.endsWith(".raw")); Arrays.sort(fs); int bad = 0;
        for (File f : fs) {
            byte[] b = Files.readAllBytes(f.toPath()); int n = b.length / (AutoSense.N * 4); AutoSense s = new AutoSense(); StringBuilder o = new StringBuilder(); int foc = 0, exp = 0;
            for (int i = 0; i < n; i++) { int r = s.push(Arrays.copyOfRange(b, i * AutoSense.N * 4, (i + 1) * AutoSense.N * 4), i * 67L); o.append(".FE".charAt(r)); if (r == 1) foc++; if (r == 2) exp++; if (a.length > 1) System.out.printf("   %d med %.0f spread %.0f move %.1f det %.2f tiles %d changed %d moved %d%n", i, s.dbgMed, s.dbgSpread, s.dbgMove, s.dbgDetail, s.dbgTiles, s.dbgChanged, s.dbgMoved); }
            char k = f.getName().charAt(0); boolean ok = k == 'F' ? foc > 0 && exp == 0 : k == 'E' ? exp > 0 && foc == 0 : foc + exp == 0; if (!ok) bad++;
            System.out.printf("%-4s %-28s %s  clip %.3f%n", ok ? "ok" : "BAD", f.getName(), o, s.clip);
        }
        System.exit(bad == 0 ? 0 : 1);
    }
}
