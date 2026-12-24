package com.eigervisuals.monitor;
import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import java.io.*;
import java.util.*;
import org.json.*;
/** The shoot report as a PDF, A4, in the Eiger look. */
final class Report {
    private final Paint t = new Paint(3), s = new Paint(3), b = new Paint(3), g = new Paint(3), line = new Paint(); private PdfDocument d; private PdfDocument.Page p; private Canvas c; private int n; private float y; private final Map<String, String> w; private String title;
    private Report(Context x, Map<String, String> words) { w = words; Typeface b0 = Typeface.createFromAsset(x.getAssets(), "fonts/Carlito-Regular.ttf"); t.setTypeface(Typeface.createFromAsset(x.getAssets(), "fonts/ProstoOne-Regular.ttf")); t.setTextSize(22); s.setTypeface(Typeface.createFromAsset(x.getAssets(), "fonts/Catamaran-Bold.ttf")); s.setTextSize(13); b.setTypeface(b0); b.setTextSize(11); g.setTypeface(b0); g.setTextSize(10); g.setColor(0xff4d4d4d); line.setColor(0xffb8b8b8); line.setStrokeWidth(.7f); }
    private String W(String k) { String v = w.get(k); return v == null ? k : v; }
    private void page() { if (p != null) d.finishPage(p); p = d.startPage(new PdfDocument.PageInfo.Builder(595, 842, ++n).create()); c = p.getCanvas(); y = 48; c.drawText(title + "   " + n, 42, 815, g); }
    private static String cut(Paint p, String s, float w) { if (p.measureText(s) <= w) return s; int k = p.breakText(s, true, w - p.measureText("..."), null); return s.substring(0, k).trim() + "..."; }
    static byte[] make(Context x, JSONObject j, File stills, Map<String, String> words) throws Exception {
        Report r = new Report(x, words); r.d = new PdfDocument(); r.title = j.optString("project"); r.page(); r.c.drawText(cut(r.t, r.title, 510), 42, r.y + 8, r.t); r.y += 30;
        JSONArray sh = j.getJSONArray("shots"); int good = 0, takes = 0, total = 0; String from = null, to = null;
        for (int i = 0; i < sh.length(); i++) { JSONObject o = sh.getJSONObject(i); JSONArray k = o.getJSONArray("takes"); if (j.optBoolean("open") && k.length() == 0) continue; total++; if (o.optBoolean("done")) good++; takes += k.length(); for (int m = 0; m < k.length(); m++) { String a = k.getJSONObject(m).getString("start"), z = k.getJSONObject(m).getString("end"); if (from == null || a.compareTo(from) < 0) from = a; if (to == null || z.compareTo(to) > 0) to = z; } }
        String sum = (from == null ? "" : from.substring(8, 10) + "/" + from.substring(5, 7) + "/" + from.substring(0, 4) + "   " + from.substring(11, 16) + "\u2013" + to.substring(11, 16) + "   ") + r.W("Good shots") + ": " + good + " / " + total + "   " + r.W("Takes") + ": " + takes; if (!j.optString("client").isEmpty()) sum = j.optString("client") + "   " + sum; r.c.drawText(cut(r.b, sum, 510), 42, r.y, r.b); r.y += 16; r.c.drawRect(42, r.y, 553, r.y + 3, red()); r.y += 22;
        for (int i = 0; i < sh.length(); i++) {
            JSONObject o = sh.getJSONObject(i); JSONArray k = o.getJSONArray("takes"); if (j.optBoolean("open") && k.length() == 0) continue; Bitmap m = null; for (int q = k.length() - 1; q >= 0 && m == null; q--) { String f = k.getJSONObject(q).optString("still"); if (!f.isEmpty() && (k.getJSONObject(q).optBoolean("good") || q == 0)) m = BitmapFactory.decodeFile(new File(stills, Shoots.safe(f)).getPath()); }
            float h = Math.max(m == null ? 40 : 86, 40 + 13 * Math.min(k.length(), 40)); if (r.y + Math.min(h, 200) > 785) r.page(); float tx = 42; if (m != null) { r.c.drawBitmap(m, null, fit(m, 42, r.y, 142, 80), r.b); tx = 198; m.recycle(); }
            r.c.drawText(cut(r.s, o.getString("n"), 553 - tx - 80), tx, r.y + 12, r.s); String st = o.optBoolean("done") ? r.W("Done") : r.W("Missing"); r.c.drawText(st, 553 - r.b.measureText(st), r.y + 12, r.b); float yy = r.y + 27; r.c.drawText(cut(r.g, (o.optInt("fps") > 0 ? o.optInt("fps") + "p  " : "") + o.optString("f") + (o.optString("notes").isEmpty() ? "" : "   " + o.optString("notes")), 553 - tx), tx, yy, r.g); yy += 14;
            for (int q = 0; q < k.length(); q++) { if (yy > 790) { r.page(); yy = r.y + 10; } JSONObject z = k.getJSONObject(q); String fl = z.optString("flag"); r.c.drawText(cut(r.b, r.W("Take") + " " + z.optInt("k", q + 1) + "   " + z.getString("start").substring(11, 19) + "   " + dur(z.optDouble("sec", 0)) + (z.optBoolean("good") ? "   " + r.W("Good") : "") + (fl.isEmpty() ? "" : "   " + r.W(fl)), 553 - tx), tx, yy, r.b); yy += 13; }
            r.y = Math.max(yy, r.y + (tx > 100 ? 86 : 30)) + 6; r.c.drawLine(42, r.y, 553, r.y, r.line); r.y += 14;
        }
        r.d.finishPage(r.p); ByteArrayOutputStream o = new ByteArrayOutputStream(); r.d.writeTo(o); r.d.close(); return o.toByteArray();
    }
    private static RectF fit(Bitmap m, float x, float y, float w, float h) { float k = Math.min(w / m.getWidth(), h / m.getHeight()), a = m.getWidth() * k, b = m.getHeight() * k; return new RectF(x + (w - a) / 2, y + (h - b) / 2, x + (w + a) / 2, y + (h + b) / 2); }
    private static Paint red() { Paint p = new Paint(); p.setColor(0xffff0000); return p; }
    static String dur(double s) { return (int) (s / 60) + ":" + String.format(Locale.ROOT, "%02d", (int) (s % 60)); }
}
