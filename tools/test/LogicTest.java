package com.eigervisuals.monitor;
import java.io.*; import java.util.*; import java.util.zip.*; import org.json.*;
public class LogicTest {
    static int n; static void is(Object a, Object b, String w) { n++; if (!String.valueOf(a).equals(String.valueOf(b))) throw new AssertionError(w + ": got " + a + ", expected " + b); }
    static byte[] zip(Object... kv) throws Exception { ByteArrayOutputStream o = new ByteArrayOutputStream(); ZipOutputStream z = new ZipOutputStream(o); for (int i = 0; i < kv.length; i += 2) { z.putNextEntry(new ZipEntry((String) kv[i])); z.write(((String) kv[i + 1]).getBytes("UTF-8")); } z.close(); return o.toByteArray(); }
    public static void main(String[] a) throws Exception {
        String usb3 = "MJPG 1920 1080 60;MJPG 3840 2160 30;YUY2 1920 1080 60;YUY2 1920 1080 30;YUY2 1280 720 60;NV12 1920 1080 60;H264 1920 1080 30;";
        is(Formats.ranked(usb3).get(0).toString().substring(5), "1920x1080 60 fps", "usb3"); is(Formats.ranked(usb3).get(0).code != 2, true, "uncompressed first");
        String usb2 = "MJPG 1920 1080 60;MJPG 1920 1080 30;MJPG 1280 720 60;YUY2 1920 1080 5;YUY2 1280 720 10;YUY2 640 480 30;";
        is(Formats.ranked(usb2).get(0), "MJPG 1920x1080 60 fps", "usb2"); is(Formats.ranked("H264 1 1 1;junk").size(), 0, "none");
        is(Formats.ranked("MJPG 1920 1080 30;YUY2 1920 1080 5;").get(0).cc, "MJPG", "a 5 fps picture is never first");
        // cube
        StringBuilder c = new StringBuilder("\uFEFFTITLE \"x\"\nLUT_3D_SIZE 2\nDOMAIN_MIN 0 0 0\n"); for (int b = 0; b < 2; b++) for (int g = 0; g < 2; g++) for (int r = 0; r < 2; r++) c.append(r + " " + g + " " + b + "\n");
        Cube q = Cube.read(new ByteArrayInputStream(c.toString().getBytes("UTF-8"))); is(q.n, 2, "cube"); is(q.rgb.remaining(), 48, "cube size"); is(q.rgb.getShort(6) & 0xffff, 0x3c00, "red runs fastest");
        is(Cube.half(.5f), 0x3800, "half"); is(Cube.half(0f), 0, "zero"); is(Cube.half(.18f) & 0xffff, 0x31c3, "0.18");
        StringBuilder o = new StringBuilder("LUT_1D_SIZE 3\n0 0 0\n.25 .25 .25\n1 1 1\n"); is(Cube.read(new ByteArrayInputStream(o.toString().getBytes())).n, 33, "1D");
        for (String bad : new String[]{"", "LUT_3D_SIZE 2\n0 0 0\n", "LUT_3D_SIZE 9999\n", "LUT_3D_SIZE 2\na b\n"}) try { Cube.read(new ByteArrayInputStream(bad.getBytes())); throw new AssertionError("accepted a broken cube: " + bad); } catch (IOException e) { n++; }
        // shoot packs
        File t = new File(System.getProperty("java.io.tmpdir"), "sh" + System.nanoTime()); Shoots s = new Shoots(t);
        String p = "{\"type\":\"eiger-shoot\",\"format\":1,\"id\":\"ab12\",\"project\":\"Caf\u00e9 promo\",\"log\":\"flog2c\",\"shots\":[{\"id\":\"s1\",\"n\":\"Cup\",\"fps\":25,\"f\":\"16:9\"},{\"id\":\"s2\",\"n\":\"Pour\",\"fps\":50,\"f\":\"9:16\"}]}";
        is(s.importPack(new ByteArrayInputStream(zip("shoot.json", p, "luts/../../evil.cube", "x"))), "ab12", "import"); is(new File(t, "evil.cube").exists(), false, "a pack cannot write outside its folder"); is(new File(s.dir("ab12"), "luts/evil.cube").exists(), true, "lut kept");
        JSONObject j = new JSONObject(s.load("ab12")); is(j.getJSONArray("shots").getJSONObject(0).getJSONArray("takes").length(), 0, "takes made");
        j.getJSONArray("shots").getJSONObject(0).put("done", true).getJSONArray("takes").put(new JSONObject("{\"k\":1,\"start\":\"2026-12-24T09:05:07.480\",\"end\":\"2026-12-24T09:05:11.480\",\"sec\":4,\"good\":true,\"flag\":\"\"}")); j.put("started", true); s.save(j.toString());
        String p2 = p.replace("\"Cup\"", "\"Cup, close\"").replace("{\"id\":\"s2\",\"n\":\"Pour\",\"fps\":50,\"f\":\"9:16\"}", "{\"id\":\"s3\",\"n\":\"New\"}"); s.importPack(new ByteArrayInputStream(zip("shoot.json", p2))); j = new JSONObject(s.load("ab12"));
        is(j.getJSONArray("shots").length(), 2, "plan updated"); is(j.getJSONArray("shots").getJSONObject(0).getString("n"), "Cup, close", "name updated"); is(j.getJSONArray("shots").getJSONObject(0).getJSONArray("takes").length(), 1, "takes survive a new plan"); is(j.getJSONArray("shots").getJSONObject(1).getInt("fps"), 25, "missing fps filled");
        String p3 = p.replaceAll("\\{\"id\":\"s1\"[^}]*\\},", ""); s.importPack(new ByteArrayInputStream(zip("shoot.json", p3))); j = new JSONObject(s.load("ab12")); is(j.getJSONArray("shots").length(), 2, "a filmed shot is kept even if the plan dropped it");
        String edl = Edl.markers(j); is(edl.contains("09:05:07:12 09:05:07:13"), true, "time of day in frames"); is(edl.contains("|C:ResolveColorGreen |M:Cup, close take 1 GOOD |D:100"), true, edl);
        ByteArrayOutputStream w = new ByteArrayOutputStream(); s.exportWrap("ab12", new byte[]{1}, w); List<String> names = new ArrayList<>(); ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(w.toByteArray())); for (ZipEntry e; (e = z.getNextEntry()) != null; ) names.add(e.getName()); is(names, "[wrap.json, markers.edl, report.pdf]", "wrap");
        for (byte[] bad : new byte[][]{zip("a", "b"), "hello".getBytes(), zip("shoot.json", "{}"), zip("shoot.json", "{\"type\":\"eiger-shoot\",\"id\":\"x\",\"shots\":[]}")}) try { s.importPack(new ByteArrayInputStream(bad)); throw new AssertionError("accepted a broken pack"); } catch (IOException e) { n++; }
        is(new JSONArray(s.list()).getJSONObject(0).getInt("done"), 1, "list");
        System.out.println(n + " logic checks passed");
    }
}
