package com.eigervisuals.monitor;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;
/** The recorded takes after they are saved: deleting them, and copying or moving them to a folder the person chose, on a drive, a card or anywhere else Android offers. */
final class Movies {
    interface Out { void copied(JSONObject d); }
    private static final String DIR = DocumentsContract.Document.MIME_TYPE_DIR; private final Context c; private final Out out; private volatile boolean stop;
    private final java.util.concurrent.ExecutorService q = java.util.concurrent.Executors.newSingleThreadExecutor();
    Movies(Context c, Out o) { this.c = c; out = o; }
    boolean delete(String uri) { if (uri.isEmpty()) return true; try { Uri u = Uri.parse(uri); return DocumentsContract.isDocumentUri(c, u) ? DocumentsContract.deleteDocument(c.getContentResolver(), u) : c.getContentResolver().delete(u, null, null) > 0; } catch (Exception e) { return false; } }
    void cancel() { stop = true; }
    void close() { stop = true; q.shutdown(); }
    /** the name of the chosen folder, or "" when it cannot be reached now */
    String name(String tree) { if (tree.isEmpty()) return ""; try { Uri t = Uri.parse(tree); String id = DocumentsContract.getTreeDocumentId(t); try (Cursor x = c.getContentResolver().query(DocumentsContract.buildDocumentUriUsingTree(t, id), new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) { if (x == null || !x.moveToFirst()) return ""; String n = x.getString(0); return n == null || n.isEmpty() ? id : n; } } catch (Exception e) { return ""; } }

    /** items: [{key, uri, name}]. With move, a take leaves the phone only after its copy was read back and is the same, byte for byte. */
    void copy(String tree, String folder, JSONArray items, boolean move) { stop = false; q.execute(() -> {
        int ok = 0, bad = 0; String why = ""; try {
            if (tree.isEmpty() || name(tree).isEmpty()) throw new IOException("away"); ContentResolver r = c.getContentResolver(); Uri t = Uri.parse(tree), dir = child(r, t, DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t)), folder);
            for (int i = 0; i < items.length() && !stop; i++) { JSONObject o = items.getJSONObject(i); Uri from = Uri.parse(o.getString("uri")), to = null; String key = o.getString("key");
                try { to = one(r, t, dir, from, o.getString("name"), i, items.length()); if (move && !delete(from.toString())) throw new IOException("delete"); ok++; out.copied(MainActivity.obj("key", key, "ok", true, "moved", move, "uri", move ? to.toString() : "")); }
                catch (Exception e) { bad++; why = why(e); android.util.Log.w("Eiger", "copy", e); out.copied(MainActivity.obj("key", key, "ok", false, "error", why)); if (why.equals(FULL) || why.equals(AWAY)) { bad += items.length() - i - 1; break; } } }
        } catch (Exception e) { bad = items.length(); why = why(e); android.util.Log.w("Eiger", "copy", e); }
        out.copied(MainActivity.obj("end", true, "done", ok, "failed", bad, "stopped", stop, "move", move, "error", why)); }); }
    private static final String AWAY = "The drive is not connected. The takes stay on the phone.", FULL = "The drive is full. The takes stay on the phone.";
    private static String why(Exception e) { String m = String.valueOf(e.getMessage()); return m.contains("ENOSPC") || m.contains("No space") ? FULL : m.equals("different") ? "A copy was not identical, so it was removed. The take stays on the phone." : m.equals("delete") ? "The copy is fine, but the take could not be removed from the phone." : e instanceof FileNotFoundException && m.equals("gone") ? "This take is no longer on the phone." : AWAY; }

    /** a folder inside the chosen one, made if it is not there */
    private static Uri child(ContentResolver r, Uri tree, Uri dir, String name) throws Exception { Object[] f = find(r, tree, dir, name, true); if (f != null) return (Uri) f[0]; Uri u = DocumentsContract.createDocument(r, dir, DIR, name); if (u == null) throw new IOException("away"); return u; }
    private static Object[] find(ContentResolver r, Uri tree, Uri dir, String name, boolean folder) { Uri l = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(dir)); try (Cursor x = r.query(l, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE}, null, null, null)) { while (x != null && x.moveToNext()) if (name.equals(x.getString(1)) && DIR.equals(x.getString(2)) == folder) return new Object[]{DocumentsContract.buildDocumentUriUsingTree(tree, x.getString(0)), x.getLong(3)}; } return null; }
    private Uri one(ContentResolver r, Uri tree, Uri dir, Uri from, String name, int i, int n) throws Exception {
        long size = 0; try (ParcelFileDescriptor p = r.openFileDescriptor(from, "r")) { if (p == null) throw new FileNotFoundException("gone"); size = p.getStatSize(); } catch (FileNotFoundException e) { throw new FileNotFoundException("gone"); }
        Object[] had = find(r, tree, dir, name, false); if (had != null && (Long) had[1] == size && Arrays.equals(hash(r, from), hash(r, (Uri) had[0]))) return (Uri) had[0];      // copied before
        Uri to = DocumentsContract.createDocument(r, dir, "video/mp4", name); if (to == null) throw new IOException("away"); boolean good = false;
        try { MessageDigest m = MessageDigest.getInstance("SHA-256"); byte[] b = new byte[1 << 20]; long done = 0, told = 0;
            try (InputStream in = r.openInputStream(from); ParcelFileDescriptor p = r.openFileDescriptor(to, "rw"); FileOutputStream o = new FileOutputStream(p.getFileDescriptor())) { int k; while ((k = in.read(b)) > 0) { if (stop) throw new IOException("stopped"); o.write(b, 0, k); m.update(b, 0, k); done += k; if (done - told > 8 << 20) { told = done; out.copied(MainActivity.obj("part", Math.round((i + .9 * done / Math.max(1, size)) / n * 100))); } } o.flush(); try { p.getFileDescriptor().sync(); } catch (IOException ignored) { } }
            if (!Arrays.equals(m.digest(), hash(r, to))) throw new IOException("different"); good = true; return to;
        } finally { if (!good) try { DocumentsContract.deleteDocument(r, to); } catch (Exception ignored) { } }
    }
    private static byte[] hash(ContentResolver r, Uri u) throws Exception { MessageDigest m = MessageDigest.getInstance("SHA-256"); byte[] b = new byte[1 << 20]; int k; try (InputStream in = r.openInputStream(u)) { while ((k = in.read(b)) > 0) m.update(b, 0, k); } return m.digest(); }
}
