package com.eigervisuals.monitor;
import java.io.*;
import java.net.*;
/** Talks only to a computer on the same network, and only after its code was scanned. */
final class Net {
    static boolean local(String h) { if (!h.matches("[0-9.]+")) return false; try { InetAddress a = InetAddress.getByName(h); return a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress(); } catch (IOException e) { return false; } }
    private static HttpURLConnection open(String u) throws IOException { HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection(); c.setConnectTimeout(6000); c.setReadTimeout(20000); c.setInstanceFollowRedirects(false); return c; }
    static InputStream get(String u) throws IOException { HttpURLConnection c = open(u); if (c.getResponseCode() != 200) throw new FileNotFoundException(); return new ByteArrayInputStream(Shoots.all(c.getInputStream(), 120 << 20)); }
    static void post(String u, byte[] b) throws IOException { HttpURLConnection c = open(u); c.setDoOutput(true); c.setRequestMethod("POST"); c.setFixedLengthStreamingMode(b.length); c.setRequestProperty("Content-Type", "application/zip"); try (OutputStream o = c.getOutputStream()) { o.write(b); } int r = c.getResponseCode(); if (r == 404) throw new FileNotFoundException(); if (r != 200) throw new IOException("answer " + r); }
}
