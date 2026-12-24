package com.eigervisuals.monitor;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
/** Lets the app the person picks in the share menu read exactly the files being shared. */
public class Files extends ContentProvider {
    static Uri uri(File f) { return new Uri.Builder().scheme("content").authority("com.eigervisuals.monitor.files").appendPath(f.getName()).build(); }
    private File file(Uri u) throws FileNotFoundException { String n = u.getLastPathSegment(); if (n == null || n.contains("/") || n.contains("..")) throw new FileNotFoundException(); File f = new File(new File(getContext().getCacheDir(), "share"), n); if (!f.exists()) throw new FileNotFoundException(); return f; }
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { String n = String.valueOf(u.getLastPathSegment()); return n.endsWith(".pdf") ? "application/pdf" : n.endsWith(".zip") ? "application/zip" : "application/octet-stream"; }
    @Override public ParcelFileDescriptor openFile(Uri u, String m) throws FileNotFoundException { return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY); }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { if (p == null) p = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}; MatrixCursor c = new MatrixCursor(p, 1); try { File f = file(u); Object[] r = new Object[p.length]; for (int i = 0; i < p.length; i++) r[i] = OpenableColumns.DISPLAY_NAME.equals(p[i]) ? f.getName() : OpenableColumns.SIZE.equals(p[i]) ? (Object) f.length() : null; c.addRow(r); } catch (FileNotFoundException ignored) { } return c; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
