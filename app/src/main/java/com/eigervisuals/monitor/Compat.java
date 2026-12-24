package com.eigervisuals.monitor;
import android.app.PendingIntent;
import android.content.*;
import android.os.Build;
import android.view.*;
/** The few things that differ between Android versions. */
final class Compat {
    static void window(Window w) { if (Build.VERSION.SDK_INT >= 28) { WindowManager.LayoutParams p = w.getAttributes(); p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES; w.setAttributes(p); } if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false); else w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION); w.setStatusBarColor(0); w.setNavigationBarColor(0); if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false); }
    /** With the bars visible, one swipe up closes the app or changes to another, as everywhere. They hide only while monitoring with the phone horizontal. */
    static void bars(Window w, boolean show) { if (!show) { immersive(w); return; } if (Build.VERSION.SDK_INT >= 30) { WindowInsetsController c = w.getInsetsController(); if (c != null) c.show(WindowInsets.Type.systemBars()); } else w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION); }
    /** left, top, right, bottom, keyboard: what the system bars and the camera hole cover */
    static int[] insets(WindowInsets i) { if (Build.VERSION.SDK_INT >= 30) { android.graphics.Insets a = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()); return new int[]{a.left, a.top, a.right, a.bottom, i.getInsets(WindowInsets.Type.ime()).bottom}; } return new int[]{i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(), i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom(), 0}; }
    private static void immersive(Window w) { if (Build.VERSION.SDK_INT >= 30) { WindowInsetsController c = w.getInsetsController(); if (c != null) { c.hide(WindowInsets.Type.systemBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); } } else w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION); }
    static void register(Context c, BroadcastReceiver r, IntentFilter f) { if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED); else c.registerReceiver(r, f); }
    /** Where a take is saved: the phone's gallery, album Eiger Monitor. */
    static final class Film { android.media.MediaMuxer mux; Runnable done; Runnable drop; String uri = ""; }
    static Film film(Context c, String name) throws java.io.IOException {
        Film f = new Film(); int mp4 = android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues(); v.put("_display_name", name + ".mp4"); v.put("mime_type", "video/mp4"); v.put("relative_path", "Movies/Eiger Monitor"); v.put("is_pending", 1);
            ContentResolver r = c.getContentResolver(); android.net.Uri u = r.insert(android.provider.MediaStore.Video.Media.getContentUri("external_primary"), v); if (u == null) throw new java.io.IOException("store"); f.uri = u.toString();
            android.os.ParcelFileDescriptor p = r.openFileDescriptor(u, "rw"); f.mux = new android.media.MediaMuxer(p.getFileDescriptor(), mp4);
            f.done = () -> { try { p.close(); } catch (java.io.IOException ignored) { } ContentValues d = new ContentValues(); d.put("is_pending", 0); r.update(u, d, null, null); }; f.drop = () -> { try { r.delete(u, null, null); } catch (Exception ignored) { } };
        } else { java.io.File d = new java.io.File(c.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES), "Eiger Monitor"); d.mkdirs(); java.io.File x = new java.io.File(d, name + ".mp4"); f.mux = new android.media.MediaMuxer(x.getPath(), mp4); f.done = () -> android.media.MediaScannerConnection.scanFile(c, new String[]{x.getPath()}, new String[]{"video/mp4"}, (p, u) -> { }); f.uri = android.net.Uri.fromFile(x).toString(); f.drop = x::delete; }
        return f;
    }
    static int mutable() { return Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0; }
    static String version(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; } }
}
