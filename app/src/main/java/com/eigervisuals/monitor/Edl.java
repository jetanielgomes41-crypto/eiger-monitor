package com.eigervisuals.monitor;
import org.json.*;
/** Timeline markers for DaVinci Resolve. The time is the time of day, the same clock the camera timecode runs on. */
final class Edl {
    static String tc(String iso, int fps) { int h = Integer.parseInt(iso.substring(11, 13)), m = Integer.parseInt(iso.substring(14, 16)), s = Integer.parseInt(iso.substring(17, 19)), ms = Integer.parseInt(iso.substring(20, 23)); return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d:%02d", h, m, s, ms * fps / 1000); }
    static String markers(JSONObject j) throws JSONException {
        JSONArray s = j.getJSONArray("shots"); int fps = j.optInt("fps", 25); if (fps < 1) fps = 25; java.util.List<Object[]> l = new java.util.ArrayList<>();
        for (int i = 0; i < s.length(); i++) { JSONObject x = s.getJSONObject(i); JSONArray t = x.getJSONArray("takes"); for (int k = 0; k < t.length(); k++) { JSONObject y = t.getJSONObject(k); l.add(new Object[]{y.getString("start"), x.getString("n") + " take " + y.optInt("k", k + 1) + (y.optBoolean("good") ? " GOOD" : "") + (y.optString("flag").isEmpty() ? "" : " (" + y.getString("flag") + ")"), y.optBoolean("good"), (int) Math.max(1, Math.round(y.optDouble("sec", 1) * fps))}); } }
        java.util.Collections.sort(l, (a, b) -> ((String) a[0]).compareTo((String) b[0]));
        StringBuilder o = new StringBuilder("TITLE: " + j.optString("project").replaceAll("[\\r\\n]", " ") + "\r\nFCM: NON-DROP FRAME\r\n\r\n"); int n = 1;
        for (Object[] x : l) { String a = tc((String) x[0], fps); String b = plus(a, fps); o.append(String.format(java.util.Locale.ROOT, "%03d  001      V     C        %s %s %s %s\r\n", n++, a, b, a, b)).append(" |C:").append((Boolean) x[2] ? "ResolveColorGreen" : "ResolveColorRed").append(" |M:").append(((String) x[1]).replaceAll("[|\\r\\n]", " ")).append(" |D:").append(x[3]).append("\r\n\r\n"); }
        return o.toString();
    }
    private static String plus(String t, int fps) { String[] p = t.split(":"); int f = Integer.parseInt(p[3]) + 1, s = Integer.parseInt(p[2]), m = Integer.parseInt(p[1]), h = Integer.parseInt(p[0]); if (f >= fps) { f = 0; s++; } if (s > 59) { s = 0; m++; } if (m > 59) { m = 0; h++; } if (h > 23) h = 0; return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d:%02d", h, m, s, f); }
}
