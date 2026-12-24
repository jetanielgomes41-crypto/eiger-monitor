package com.eigervisuals.monitor;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;
/** Every shoot is a folder on the phone: shoot.json, luts, stills. Nothing leaves the phone unless the person sends it. */
final class Shoots {
    final File root;
    Shoots(File files) { root = new File(files, "shoots"); root.mkdirs(); }
    static String safe(String s) { String x = s == null ? "" : s.replaceAll("[^A-Za-z0-9._-]", "_"); while (x.startsWith(".")) x = x.substring(1); return x.isEmpty() ? "x" : x.length() > 80 ? x.substring(x.length() - 80) : x; }
    File dir(String id) { return new File(root, safe(id)); }
    static String read(File f) throws IOException { try (InputStream i = new FileInputStream(f)) { return new String(all(i, 1 << 26), "UTF-8"); } }
    static byte[] all(InputStream i, int max) throws IOException { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[65536]; int n; while ((n = i.read(b)) > 0) { o.write(b, 0, n); if (o.size() > max) throw new IOException("too large"); } return o.toByteArray(); }
    /** written to a second file first, so a flat battery never leaves half a shoot */
    static void write(File f, byte[] d) throws IOException { File t = new File(f.getPath() + ".tmp"); try (FileOutputStream o = new FileOutputStream(t)) { o.write(d); o.getFD().sync(); } if (!t.renameTo(f)) { f.delete(); if (!t.renameTo(f)) throw new IOException("rename"); } }
    synchronized void save(String json) throws Exception { JSONObject j = new JSONObject(json); File d = dir(j.getString("id")); d.mkdirs(); j.put("saved", System.currentTimeMillis()); write(new File(d, "shoot.json"), j.toString().getBytes("UTF-8")); }
    synchronized String load(String id) { try { return read(new File(dir(id), "shoot.json")); } catch (Exception e) { return ""; } }
    synchronized String list() throws JSONException {
        List<JSONObject> l = new ArrayList<>(); File[] ds = root.listFiles(); if (ds != null) for (File d : ds) try {
            JSONObject j = new JSONObject(read(new File(d, "shoot.json"))), o = new JSONObject(); JSONArray s = j.getJSONArray("shots"); int done = 0, total = 0, takes = 0;
            for (int i = 0; i < s.length(); i++) { JSONObject x = s.getJSONObject(i); int t = x.getJSONArray("takes").length(); takes += t; if (x.optBoolean("done")) done++; if (!(j.optBoolean("open") && t == 0)) total++; }
            if (j.optBoolean("open") && takes == 0) continue;     // a preset that was opened and never used
            l.add(o.put("id", j.getString("id")).put("project", j.optString("project")).put("studio", j.optBoolean("studio")).put("started", takes > 0).put("finished", j.optBoolean("finished")).put("done", done).put("total", total).put("saved", j.optLong("saved")));
        } catch (Exception ignored) { }
        Collections.sort(l, (a, b) -> { boolean fa = a.optBoolean("finished"), fb = b.optBoolean("finished"); return fa != fb ? (fa ? 1 : -1) : Long.compare(b.optLong("saved"), a.optLong("saved")); });
        return new JSONArray(l).toString();
    }
    /** Opens a shoot pack (a zip with shoot.json and maybe LUTs). If the shoot is already here, the takes stay and only the plan is updated. */
    synchronized String importPack(InputStream in) throws Exception {
        JSONObject j = null; Map<String, byte[]> luts = new LinkedHashMap<>(); long size = 0;
        try (ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e; while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory()) continue; String n = e.getName().substring(e.getName().lastIndexOf('/') + 1); byte[] b = all(z, 40 << 20); size += b.length; if (size > 120 << 20) throw new IOException("too large");
                if (n.equals("shoot.json")) j = new JSONObject(new String(b, "UTF-8")); else if (n.toLowerCase(Locale.ROOT).endsWith(".cube")) luts.put(safe(n), b);
            }
        }
        if (j == null || !"eiger-shoot".equals(j.optString("type")) || j.optJSONArray("shots") == null || j.getJSONArray("shots").length() == 0) throw new IOException("not a shoot");
        if (j.optInt("format") > 1) throw new IOException("newer");
        String id = j.getString("id"); File d = dir(id); d.mkdirs(); JSONArray in2 = j.getJSONArray("shots"), out = new JSONArray(); Map<String, JSONObject> old = new LinkedHashMap<>(); JSONObject o = null;
        String had = load(id); if (!had.isEmpty()) { o = new JSONObject(had); JSONArray s = o.getJSONArray("shots"); for (int i = 0; i < s.length(); i++) old.put(s.getJSONObject(i).getString("id"), s.getJSONObject(i)); }
        for (int i = 0; i < in2.length(); i++) {
            JSONObject x = in2.getJSONObject(i), y = old.remove(x.getString("id"));
            x.put("takes", y == null ? new JSONArray() : y.getJSONArray("takes")).put("done", y != null && y.optBoolean("done")); if (x.optInt("fps") <= 0) x.put("fps", 25); if (x.optString("f").isEmpty()) x.put("f", "16:9"); if (x.optString("n").isEmpty()) x.put("n", String.valueOf(i + 1)); out.put(x);
        }
        for (JSONObject y : old.values()) if (y.getJSONArray("takes").length() > 0 || y.optBoolean("added")) out.put(y);      // filmed or added on set: never thrown away
        j.put("shots", out).put("studio", true).put("i", o == null ? 0 : Math.min(o.optInt("i"), out.length() - 1)); if (o != null && o.optBoolean("started")) j.put("started", true);
        File ld = new File(d, "luts"); if (!luts.isEmpty()) { ld.mkdirs(); for (Map.Entry<String, byte[]> e : luts.entrySet()) write(new File(ld, e.getKey()), e.getValue()); j.put("lut", luts.keySet().iterator().next()); }
        save(j.toString()); return id;
    }
    /** What goes back to Production Studio. */
    synchronized void exportWrap(String id, byte[] pdf, OutputStream os) throws Exception {
        JSONObject j = new JSONObject(load(id)); j.put("type", "eiger-wrap"); JSONArray sh = j.optJSONArray("shots"); for (int i = 0; sh != null && i < sh.length(); i++) { JSONArray k = sh.getJSONObject(i).optJSONArray("takes"); for (int q = 0; k != null && q < k.length(); q++) k.getJSONObject(q).remove("uri"); }
        try (ZipOutputStream z = new ZipOutputStream(os)) {
            put(z, "wrap.json", j.toString(1).getBytes("UTF-8")); put(z, "markers.edl", Edl.markers(j).getBytes("UTF-8")); if (pdf != null) put(z, "report.pdf", pdf);
            File[] s = new File(dir(id), "stills").listFiles(); if (s != null) for (File f : s) if (f.getName().endsWith(".jpg")) try (InputStream i = new FileInputStream(f)) { put(z, "stills/" + f.getName(), all(i, 20 << 20)); }
        }
    }
    private static void put(ZipOutputStream z, String n, byte[] b) throws IOException { z.putNextEntry(new ZipEntry(n)); z.write(b); z.closeEntry(); }
    synchronized void delete(String id) { rm(dir(id)); }
    private static void rm(File f) { File[] l = f.listFiles(); if (l != null) for (File x : l) rm(x); f.delete(); }
}
