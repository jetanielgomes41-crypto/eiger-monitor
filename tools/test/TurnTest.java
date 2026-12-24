package com.eigervisuals.monitor;
import java.io.*; import java.nio.file.*; import java.util.*;
public class TurnTest {
    public static void main(String[] a) throws Exception {
        File[] fs = new File(a[0]).listFiles((d, n) -> n.endsWith(".raw")); Arrays.sort(fs); int bad = 0; if (fs.length < 20) throw new Error("sequences missing");
        for (int step : new int[]{1, 3}) for (File f : fs) {
            byte[] b = Files.readAllBytes(f.toPath()); int n = b.length / 57600; TurnSense s = new TurnSense(); String o = ""; boolean p = false;
            for (int i = 0; i < n; i += step) { int r = s.push(Arrays.copyOfRange(b, i * 57600, (i + 1) * 57600), 1000 + i * 67L); if (r != 0) o += r == 1 ? "R" : "L"; p |= s.pillar; }
            if (p) o += "P"; String k = f.getName().replaceAll("_.*", "").replace("N", ""); boolean ok = o.equals(k); if (!ok) bad++;
            System.out.printf("%-4s %-22s step %d  got '%s'  last likeness %.2f, turned %.2f / %.2f%n", ok ? "ok" : "BAD", f.getName(), step, o, s.dbg0, s.dbgR, s.dbgL);
        }
        System.exit(bad == 0 ? 0 : 1);
    }
}
