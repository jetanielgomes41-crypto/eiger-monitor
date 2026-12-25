package com.eigervisuals.monitor;
import android.*;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.hardware.usb.*;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;
/** One screen: the picture at the back, the page with the controls on top. */
public class MainActivity extends Activity implements Engine.Out, Ptp.Out {
    static final String PERM = "com.eigervisuals.monitor.USB", HOST = "https://app.local/"; static final int PICK_LUT = 5, PICK_DRIVE = 6;
    private WebView web; Engine eng; private Shoots shoots; private UsbManager usb; private final Handler ui = new Handler(Looper.getMainLooper());
    private JSONObject set; private volatile String mode = "start"; private boolean ready; private volatile boolean practice; private final List<String> queue = new ArrayList<>(); private String openId;
    private UsbDevice capDev, camDev; private UsbDeviceConnection capConn; private volatile Ptp ptp; private volatile boolean ownCam, usbPicture; private String camModel = ""; private int camBat; private boolean camOn; private final Set<String> asked = new HashSet<>();
    private Sound sound; private ClientScreen client; private DisplayManager dm; private String lastLut = "?"; private String sendId;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); Compat.window(getWindow()); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        shoots = new Shoots(getFilesDir()); luts().mkdirs(); usb = (UsbManager) getSystemService(USB_SERVICE); dm = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        set = new JSONObject(); try { set.put("curve", "flog2c").put("lut", "").put("auto", true).put("remind", true).put("sound", true).put("control", false).put("name", "EIGER VISUALS").put("range", "auto").put("turn", "auto").put("rec", "auto").put("stay", "normal").put("after", "none").put("slide", "auto").put("flip", false).put("fill", false).put("peak", "normal"); JSONObject s = new JSONObject(getPreferences(0).getString("settings", "{}")); for (Iterator<String> i = s.keys(); i.hasNext(); ) { String k = i.next(); set.put(k, s.get(k)); } } catch (JSONException ignored) { }
        movies = new Movies(this, d -> ev("copy", d)); sound = new Sound((AudioManager) getSystemService(AUDIO_SERVICE), t -> ev("sound", obj("t", t)));
        eng = new Engine(this, this); eng.curve(set.optString("curve"), set.optString("range"));
        FrameLayout f = new FrameLayout(this); f.setBackgroundColor(Color.BLACK); SurfaceView v = new SurfaceView(this); f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        v.getHolder().addCallback(new SurfaceHolder.Callback() { public void surfaceCreated(SurfaceHolder h) { } public void surfaceChanged(SurfaceHolder h, int k, int w, int hh) { eng.surface(0, h.getSurface(), w, hh); } public void surfaceDestroyed(SurfaceHolder h) { eng.gone(0); } });
        web = new WebView(this); web.setBackgroundColor(Color.TRANSPARENT); web.setOverScrollMode(View.OVER_SCROLL_NEVER); web.setHapticFeedbackEnabled(false); web.setLongClickable(false); web.setOnLongClickListener(x -> true); WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setTextZoom(100); s.setSupportZoom(false);
        web.setWebViewClient(new Local()); web.addJavascriptInterface(new Bridge(), "EM"); f.addView(web, new FrameLayout.LayoutParams(-1, -1)); setContentView(f); turning(); f.setOnApplyWindowInsetsListener((q, n) -> { ins = Compat.insets(n); ev("insets", insets()); return n; });
        IntentFilter i = new IntentFilter(PERM); i.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); i.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED); Compat.register(this, usbEvents, i);
        Scan.prepare(this); dm.registerDisplayListener(new DisplayManager.DisplayListener() { public void onDisplayAdded(int d) { screens(); } public void onDisplayRemoved(int d) { screens(); } public void onDisplayChanged(int d) { } }, ui);
        if (Build.HARDWARE.contains("ranchu") && getIntent().getBooleanExtra("test", false)) WebView.setWebContentsDebuggingEnabled(true);     // only inside the test emulator
        practice = getIntent().getBooleanExtra("practice", false); if (practice) eng.practice(true); web.loadUrl(HOST + "ui/index.html"); intent(getIntent()); screens();
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); intent(i); }
    @Override protected void onResume() { super.onResume(); bars(); web.onResume(); scanUsb(); }
    @Override protected void onPause() { super.onPause(); }
    @Override public void onWindowFocusChanged(boolean h) { super.onWindowFocusChanged(h); if (h) bars(); }
    @Override public void onConfigurationChanged(android.content.res.Configuration c) { super.onConfigurationChanged(c); bars(); }
    private boolean wide() { return getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE; }
    private void bars() { Compat.bars(getWindow(), !(wide() && (mode.equals("mon") || mode.equals("take")))); }
    private volatile boolean rolling;
    /** The screen follows the phone, also when the phone's own rotation is locked. During a take it stays as it is. */
    private void turning() { String t = set.optString("turn"); int o = rolling ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED : t.equals("wide") ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : t.equals("tall") ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR; if (getRequestedOrientation() != o) setRequestedOrientation(o); }
    private int[] ins = {0, 0, 0, 0, 0}; private JSONObject insets() { float k = getResources().getDisplayMetrics().density; return obj("l", Math.round(ins[0] / k), "t", Math.round(ins[1] / k), "r", Math.round(ins[2] / k), "b", Math.round(ins[3] / k), "k", Math.round(ins[4] / k)); }
    @Override protected void onDestroy() { super.onDestroy(); try { unregisterReceiver(usbEvents); } catch (Exception ignored) { } rec(false, false, ""); recQ.shutdown(); try { recQ.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { } movies.close(); if (ptp != null) ptp.end(); closeCapture(); if (client != null) client.dismiss(); eng.practice(false); web.destroy(); }
    @Override public void onBackPressed() { ev("back", new JSONObject()); }
    @Override public boolean onKeyDown(int k, KeyEvent e) { if (("mon".equals(mode) || "take".equals(mode)) && (k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_UP)) { if (e.getRepeatCount() == 0 && "mon".equals(mode)) ev("rec", new JSONObject()); return true; } return super.onKeyDown(k, e); }

    /* ---------- messages to the page ---------- */
    static JSONObject obj(Object... kv) { JSONObject o = new JSONObject(); try { for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (JSONException ignored) { } return o; }
    void ev(String n, JSONObject d) { ui.post(() -> { String s = "EMev(" + JSONObject.quote(n) + "," + d.toString().replace("\u2028", " ").replace("\u2029", " ") + ")"; if (!ready) queue.add(s); else web.evaluateJavascript(s, null); }); }
    private JSONObject source() { JSONObject o = practice ? obj("on", true, "sample", true, "foc", eng.foc, "exp", eng.exp) : obj("on", live, "sample", false, "tap", (eng.camCan & 1L << 21) != 0 && lensHere(), "lens", lensHere() && eng.canSlide(0), "expo", lensHere() && eng.canSlide(1), "direct", ownCam || usbPicture); try { o.put("a", eng.shape()).put("rec", phoneRec()).put("free", Math.round(free() / 1e8) / 10.0); } catch (JSONException ignored) { } return o; }
    private long free() { try { return new StatFs(Environment.getExternalStorageDirectory().getPath()).getAvailableBytes(); } catch (Exception e) { return Long.MAX_VALUE / 2; } }
    /** Automatic: the phone records when the picture comes straight from a camera that cannot be told to record. */
    private boolean phoneRec() { String r = set.optString("rec"); if (r.equals("on")) return true; if (r.equals("off") || practice) return false; Ptp p = ptp; return live && (ownCam || (usbPicture && (p == null || !p.movie))); }
    private final java.util.concurrent.ExecutorService recQ = java.util.concurrent.Executors.newSingleThreadExecutor(); private Rec film; private Compat.Film file; private String filmName = "";
    private void rec(boolean on, boolean fromCam, String name) {
        if (rolling == on && !on) return; rolling = on; ui.post(() -> turning()); Ptp p = ptp; if (!fromCam && p != null) p.record(on); final boolean phone = phoneRec();
        if (recQ.isShutdown()) return; recQ.execute(() -> { if (on) beginFilm(phone, name); else endFilm(); });
    }
    private void beginFilm(boolean phone, String name) {
        boolean mic = Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == 0;
        if (phone) { String n = name.replaceAll("[^\\p{L}\\p{N} ._-]", " ").replaceAll("\\s+", " ").trim(); if (n.length() > 90) n = n.substring(0, 90).trim(); filmName = n.isEmpty() ? "Take" : n;
            if (free() < 300e6) ev("saved", obj("error", "The phone is full. This take is not saved.")); else if (!eng.picture()) ev("saved", obj("error", "The phone could not record this take."));
            else try { file = Compat.film(this, filmName); int[] s = eng.recSize(); film = new Rec(file.mux, s[0], s[1], eng.rate(), mic, file.done); eng.recTo(film); ev("saving", obj("w", s[0], "h", s[1])); } catch (Exception e) { android.util.Log.e("Eiger", "record", e); eng.err = "record " + e; if (file != null) file.drop.run(); film = null; file = null; ev("saved", obj("error", "The phone could not record this take.")); } }
        final Rec r = film; if (mic && (r != null || (set.optBoolean("sound") && !practice))) sound.start(r == null ? null : r::pcm, set.optBoolean("sound") && !practice);
    }
    private void endFilm() { eng.recTo(null); sound.stop(); Rec r = film; film = null; Compat.Film f = file; file = null; if (r == null) return; r.finish(e -> { if (!r.note.isEmpty()) eng.err = r.note; else if (!r.heard()) eng.err = "no sound came: " + sound.info; if (e != null) { eng.err = "record " + e; f.drop.run(); ev("saved", obj("error", "The phone could not record this take.")); } else ev("saved", obj("ok", true, "name", filmName + ".mp4", "uri", f.uri, "mute", !r.heard(), "mb", Math.max(1, Math.round(r.mb())))); }); }
    private volatile boolean live; private JSONObject camera() { return camOn ? obj("on", true, "model", camModel, "battery", camBat, "fps", 0, "movie", ptp != null && ptp.movie, "tap", ptp != null && ptp.focus, "host", ptp != null && ptp.kept) : obj("on", false); }
    @Override public void auto(int k) { ev("auto", obj("k", k == AutoSense.FOCUS || k == AutoSense.STILL_FOCUS ? "focus" : k == AutoSense.ZOOM ? "zoom" : "exposure", "keep", k == AutoSense.STILL_FOCUS || k == AutoSense.STILL_EXPOSURE)); }
    @Override public void turned(int q) { ev("turn", obj("q", q)); }
    @Override public void shape(boolean v) { ev("shape", obj("v", v)); }
    @Override public void started(Formats.F f) { live = true; ev("source", source()); }
    @Override public void failed(String why) { live = false; ev("source", source()); }
    @Override public void state(boolean on, Ptp p, int bat) { ui.post(() -> { if (p != ptp) return; camOn = on; camModel = p.model; camBat = bat; if (!on) { ptp = null; camDev = null; lastCam = p.info(); if (usbPicture) { usbPicture = false; live = false; eng.direct(false); ev("source", source()); } } ev("camera", camera()); }); }
    private Movies movies; private String drive() { return getPreferences(0).getString("drive", ""); }
    private volatile String lastCam = "";
    @Override public void picture(byte[] j) { if (usbPicture) eng.jpeg(j); }
    @Override public void focused(int r) { ev("focus", obj("r", r)); }
    @Override public void movie(boolean on, boolean ok) { ev("movie", obj("on", on, "ok", ok)); }
    @Override public void focusTurned() { if (set.optBoolean("auto")) auto(AutoSense.FOCUS); }
    @Override public void slid(int kind, String text, float at, String error) { ev("slid", obj("k", kind, "t", text, "at", at, "error", error)); }
    @Override public void panel(List<Ptp.Row> rows, List<String[]> cards, String error) { try { JSONArray a = new JSONArray(), c = new JSONArray(); for (Ptp.Row r : rows) a.put(obj("p", r.prop, "n", r.name, "now", r.now, "locked", r.locked, "v", new JSONArray(r.values), "t", new JSONArray(r.texts))); for (String[] s : cards) c.put(new JSONArray(Arrays.asList(s))); ev("panel", obj("rows", a, "cards", c, "error", error)); } catch (RuntimeException ignored) { } }
    /** A capture adapter only passes the picture on, even when its chip claims to have a lens. */
    private static final Set<Integer> ADAPTERS = new HashSet<>(Arrays.asList(0x534D, 0x345F, 0x0FD9, 0x07CA, 0x2935, 0x32ED, 0x1E4E, 0x1B80, 0x1EDB)); private boolean lensHere() { UsbDevice d = capDev; return d != null && !ADAPTERS.contains(d.getVendorId()); }
    /** why the phone cannot reach the lens or the exposure right now, and what to do */
    private String why() {
        if (ptp != null) return "The camera does not offer this in the mode it is in now."; for (UsbDevice d : usb.getDeviceList().values()) if (d.getVendorId() == 0x04CB && Ptp.find(d) != null && !set.optBoolean("control")) return "ask";
        return ownCam ? "In webcam mode the camera sends its picture but takes no orders. On a Fujifilm, choose USB TETHER SHOOTING AUTO instead." : "HDMI only carries the picture. To focus from here, connect the camera by USB too, through a hub, on USB TETHER SHOOTING AUTO.";
    }
    @Override public void exposureChanged() { if (set.optBoolean("auto")) auto(AutoSense.EXPOSURE); }

    /* ---------- USB ---------- */
    private final BroadcastReceiver usbEvents = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { UsbDevice d = i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
        if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction()) && d != null) { asked.remove(d.getDeviceName()); if (d.equals(capDev)) { closeCapture(); ev("source", source()); } if (d.equals(camDev) && ptp != null) ptp.end(); } else ui.postDelayed(() -> scanUsb(), 300); } };
    private static boolean isVideo(UsbDevice d) { boolean v = false; for (int i = 0; i < d.getInterfaceCount(); i++) if (d.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_VIDEO) v = true; return v; }
    /** makers of cameras: Fujifilm, Canon, Nikon, Sony, Panasonic, Olympus, Sigma, Leica, GoPro, DJI */
    private static final Set<Integer> CAMERAS = new HashSet<>(Arrays.asList(0x04CB, 0x04A9, 0x04B0, 0x054C, 0x04DA, 0x07B4, 0x33A2, 0x1003, 0x1A98, 0x2672, 0x2CA3));
    private boolean allow(UsbDevice d) { if (usb.hasPermission(d)) return true; if (asked.add(d.getDeviceName())) usb.requestPermission(d, PendingIntent.getBroadcast(this, 0, new Intent(PERM).setPackage(getPackageName()), Compat.mutable())); return false; }
    private void scanUsb() {
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (isVideo(d) && capDev == null) {
                if (Build.VERSION.SDK_INT >= 23) { List<String> p = new ArrayList<>(); if (checkSelfPermission(Manifest.permission.CAMERA) != 0) p.add(Manifest.permission.CAMERA); if (set.optBoolean("sound") && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != 0 && !getPreferences(0).getBoolean("askedSound", false)) { p.add(Manifest.permission.RECORD_AUDIO); getPreferences(0).edit().putBoolean("askedSound", true).apply(); } if (!p.isEmpty()) { if (p.contains(Manifest.permission.CAMERA) && !asked.add("camera")) continue; requestPermissions(p.toArray(new String[0]), 1); if (p.contains(Manifest.permission.CAMERA)) return; } }
                if (!allow(d)) return; UsbDeviceConnection c = usb.openDevice(d); if (c == null) continue; capDev = d; capConn = c; practice = false; usbPicture = false; ownCam = CAMERAS.contains(d.getVendorId()); eng.practice(false); eng.direct(false); eng.open(c.getFileDescriptor());
            } else if (!set.optBoolean("control") && capDev == null && d.getVendorId() == 0x04CB && Ptp.find(d) != null && !isVideo(d) && asked.add("hint " + d.getDeviceName())) ev("hint", new JSONObject());
            else if (set.optBoolean("control") && d.getVendorId() == 0x04CB && Ptp.find(d) != null && ptp == null) { if (!allow(d)) return; UsbDeviceConnection c = usb.openDevice(d); if (c == null) continue; camDev = d; boolean pic = capDev == null; if (pic) { practice = false; eng.practice(false); usbPicture = true; ownCam = false; eng.direct(true); } ptp = new Ptp(Ptp.usb(d, c), this, pic); ptp.start(); }
        }
    }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { scanUsb(); }
    private void closeCapture() { live = false; ownCam = false; capDev = null; eng.close(); UsbDeviceConnection c = capConn; capConn = null; if (c != null) eng.h.post(c::close); }

    /* ---------- the second screen ---------- */
    private void screens() { Display[] d = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION); if (d.length == 0) { if (client != null) { client.dismiss(); client = null; } return; } if (client != null && client.getDisplay().getDisplayId() == d[0].getDisplayId()) return; if (client != null) client.dismiss(); try { client = new ClientScreen(this, d[0], eng, set.optString("name")); client.show(); } catch (WindowManager.InvalidDisplayException e) { client = null; } }

    /* ---------- files coming in ---------- */
    private File luts() { return new File(getFilesDir(), "luts"); }
    private void intent(Intent i) { if (i == null || i.getAction() == null) return; Uri u = null; if (Intent.ACTION_VIEW.equals(i.getAction())) u = i.getData(); else if (Intent.ACTION_SEND.equals(i.getAction())) u = i.getParcelableExtra(Intent.EXTRA_STREAM); if (u == null) return; final Uri x = u; setIntent(new Intent()); if ("http".equals(x.getScheme())) { got(x.toString()); return; } bg(() -> { String n = name(x); if (n.toLowerCase(Locale.ROOT).endsWith(".cube")) lutIn(x, n); else pack(getContentResolver().openInputStream(x)); }, "pack"); }
    private String name(Uri u) { try (android.database.Cursor c = getContentResolver().query(u, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) { if (c != null && c.moveToFirst()) return c.getString(0); } catch (Exception ignored) { } return String.valueOf(u.getLastPathSegment()); }
    interface Job { void run() throws Exception; }
    private void bg(Job j, String kind) { new Thread(() -> { try { j.run(); } catch (Exception e) { android.util.Log.w("Eiger", kind, e); ev(kind, obj("ok", false, "error", why(e, kind))); } }).start(); }
    private static String why(Exception e, String k) { if (e instanceof IOException && "newer".equals(e.getMessage())) return "This shoot was made with a newer version. Update the app."; if (e instanceof ConnectException || e instanceof SocketTimeoutException || e instanceof NoRouteToHostException || e instanceof UnknownHostException) return "The computer did not answer. Use the same Wi-Fi on both, or send the file another way."; if (e instanceof FileNotFoundException && !k.equals("lut")) return "This code is no longer valid. Show a new one."; return k.equals("lut") ? "This is not a working .cube file." : k.equals("sent") ? "It could not be sent. Try again, or use Other ways." : "This file is not a shoot from Production Studio."; }
    private void pack(InputStream in) throws Exception { if (in == null) throw new IOException("empty"); String id = shoots.importPack(in); ev("pack", obj("id", id)); }
    private void lutIn(Uri u, String n) throws Exception { byte[] b; try (InputStream i = getContentResolver().openInputStream(u)) { b = Shoots.all(i, 40 << 20); } Cube.read(new ByteArrayInputStream(b)); String f = Shoots.safe(n); if (!f.toLowerCase(Locale.ROOT).endsWith(".cube")) f += ".cube"; Shoots.write(new File(luts(), f), b); ev("lut", obj("name", f)); }
    /** The code on the computer screen is an address on the same Wi-Fi: /p/ gives a shoot, /r/ takes one back. */
    void got(String t) {
        Uri u = Uri.parse(t == null ? "" : t.trim()); String p = String.valueOf(u.getPath());
        if (!"http".equals(u.getScheme()) || u.getHost() == null || !Net.local(u.getHost()) || !(p.startsWith("/p/") || p.startsWith("/r/"))) { ev(sendId != null ? "sent" : "pack", obj("ok", false, "error", "This code is not from Production Studio.")); return; }
        if (p.startsWith("/p/")) bg(() -> pack(Net.get(t.trim())), "pack"); else { final String id = sendId; if (id == null) { ev("pack", obj("error", "Open the finished shoot first, then scan this code.")); return; } bg(() -> { ByteArrayOutputStream o = new ByteArrayOutputStream(); shoots.exportWrap(id, pdf(id), o); Net.post(t.trim(), o.toByteArray()); ev("sent", obj("ok", true)); }, "sent"); }
    }
    private byte[] pdf(String id) { try { JSONObject j = new JSONObject(shoots.load(id)); return Report.make(this, j, new File(shoots.dir(id), "stills"), words); } catch (Exception e) { android.util.Log.w("Eiger", "report", e); return null; } }
    private final Map<String, String> words = new HashMap<>();
    @Override protected void onActivityResult(int r, int c, Intent i) { if (r == PICK_LUT && c == RESULT_OK && i != null && i.getData() != null) { Uri u = i.getData(); bg(() -> lutIn(u, name(u)), "lut"); }
        else if (r == PICK_DRIVE && c == RESULT_OK && i != null && i.getData() != null) { Uri u = i.getData(); try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (SecurityException ignored) { } getPreferences(0).edit().putString("drive", u.toString()).apply(); ev("drive", obj("name", movies.name(u.toString()))); } }
    private void useLut(String shootId) { String own = ""; if (shootId != null && !shootId.isEmpty()) try { own = new JSONObject(shoots.load(shootId)).optString("lut"); } catch (JSONException ignored) { } File f = own.isEmpty() ? null : new File(shoots.dir(shootId), "luts/" + Shoots.safe(own)); if (f == null || !f.exists()) f = set.optString("lut").isEmpty() ? null : new File(luts(), Shoots.safe(set.optString("lut"))); String key = String.valueOf(f); if (key.equals(lastLut)) return; lastLut = key; final File g = f; if (g == null || !g.exists()) { eng.lut(null); return; } new Thread(() -> { try (InputStream in = new FileInputStream(g)) { eng.lut(Cube.read(in)); } catch (Exception e) { eng.lut(null); } }).start(); }

    private String usbList() { StringBuilder s = new StringBuilder(); try { for (UsbDevice d : usb.getDeviceList().values()) { s.append(String.format("\nUSB %04x:%04x %s, parts", d.getVendorId(), d.getProductId(), d.getProductName())); for (int i = 0; i < d.getInterfaceCount(); i++) s.append(String.format(" %d.%d", d.getInterface(i).getInterfaceClass(), d.getInterface(i).getInterfaceSubclass())); } } catch (RuntimeException ignored) { } return s.toString(); }
    /** The page and its files come from inside the app. Nothing is loaded from the internet. */
    private final class Local extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return serve(r.getUrl()); }
        @Override public boolean shouldOverrideUrlLoading(WebView v, String u) { return !u.startsWith(HOST); }
        private WebResourceResponse serve(Uri u) { String p = String.valueOf(u.getPath()); try { if (!"app.local".equals(u.getHost()) || p.contains("..")) throw new IOException(); InputStream in; if (p.startsWith("/still/")) { String[] q = p.split("/"); in = new FileInputStream(new File(shoots.dir(q[2]), "stills/" + Shoots.safe(q[3]))); } else in = getAssets().open(p.substring(1)); String m = p.endsWith(".html") ? "text/html" : p.endsWith(".js") ? "text/javascript" : p.endsWith(".css") ? "text/css" : p.endsWith(".woff2") ? "font/woff2" : "image/jpeg"; return new WebResourceResponse(m, "utf-8", in); } catch (Exception e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", new HashMap<>(), new ByteArrayInputStream(new byte[0])); } }
    }
    /** Everything the page may ask the phone. */
    private final class Bridge {
        @JavascriptInterface public String state() { return obj("settings", set, "source", source(), "camera", camera(), "insets", insets(), "open", openId == null ? "" : openId, "lang", Locale.getDefault().getLanguage()).toString(); }
        @JavascriptInterface public void ready() { ui.post(() -> { ready = true; for (String s : queue) web.evaluateJavascript(s, null); queue.clear(); useLut(null); }); }
        @JavascriptInterface public void words(String j) { try { JSONObject o = new JSONObject(j); for (Iterator<String> i = o.keys(); i.hasNext(); ) { String k = i.next(); words.put(k, o.getString(k)); } } catch (JSONException ignored) { } }
        @JavascriptInterface public void gl(double a, double b, double p, double d, double fc, double pk, double x, double y, double z, double sharp) { eng.view((float) a, (float) b, (float) p, (float) d, (float) fc, (float) pk, (float) x, (float) y, (float) z, (float) sharp); }
        @JavascriptInterface public void sample(double f, double e) { eng.sampleSet((float) f, (float) e); }
        @JavascriptInterface public void practice(boolean on) { ui.post(() -> { if (capDev != null) return; practice = on; eng.practice(on); ev("source", source()); }); }
        @JavascriptInterface public void frame(double x, double y, double w, double h, boolean tall, int turn, double cw, double ch, double fw, double fh, double a) { eng.frame((float) x, (float) y, (float) w, (float) h, tall, turn, (float) cw, (float) ch, (float) fw, (float) fh, (float) a); }
        @JavascriptInterface public void sampleTurn(int r) { if (r == 9) { eng.sampleSize(1080, 720); ui.postDelayed(() -> ev("source", source()), 600); } else eng.sampleTurn = r; }
        @JavascriptInterface public void mode(String m) { mode = m; ui.post(() -> bars()); eng.senseOn = "mon".equals(m); if (!"wrap".equals(m)) sendId = null; }
        @JavascriptInterface public String shoots() { try { return shoots.list(); } catch (JSONException e) { return "[]"; } }
        @JavascriptInterface public String load(String id) { return shoots.load(id); }
        @JavascriptInterface public void save(String j) { try { shoots.save(j); } catch (Exception e) { android.util.Log.e("Eiger", "save", e); } }
        @JavascriptInterface public void use(String id, String curve) { eng.curve(curve, set.optString("range")); ui.post(() -> useLut(id)); }
        @JavascriptInterface public void rec(boolean on, boolean fromCam, String name) { MainActivity.this.rec(on, fromCam, name); }
        @JavascriptInterface public String tap(double x, double y, boolean punched) { float[] p = eng.at((float) x, (float) y, punched); Ptp c = ptp; if (c != null && c.focusAt(p[0], p[1])) return ""; if (!lensHere() || (eng.camCan & 1L << 21) == 0) return why(); eng.focus(p[0], p[1]); ev("focus", obj("r", 2)); return ""; }
        /** what: 0 focus, 1 exposure. phase: 0 begin, 1 move, 2 end. Answers "" or why it cannot. */
        /** why the phone cannot change the focus or the exposure now, empty when it can */
        @JavascriptInterface public String reason() { return ptp != null || lensHere() && (eng.canSlide(0) || eng.canSlide(1)) ? "" : why(); }
        @JavascriptInterface public String slide(int what, double v, int phase, String which) { Ptp c = ptp; if (c != null) { c.slide(what, v, phase, which); return ""; } if (lensHere() && eng.canSlide(what)) { eng.slide(what, v, phase); return ""; } return why(); }
        @JavascriptInterface public boolean panel() { Ptp c = ptp; if (c == null) return false; c.panel(); return true; }
        @JavascriptInterface public void change(int prop, double v) { Ptp c = ptp; if (c != null) c.change(prop, (long) v); }
        @JavascriptInterface public void release() { Ptp c = ptp; if (c != null) c.release(); }
        /** movies: a list of addresses. Copies on a drive stay. */
        @JavascriptInterface public void remove(String id, String still, String movies0, boolean whole) { recQ.execute(() -> { try { JSONArray a = new JSONArray(movies0); for (int i = 0; i < a.length(); i++) { String u = a.getString(i); if (!u.startsWith("file:")) movies.delete(u); else new File(Uri.parse(u).getPath()).delete(); } } catch (JSONException ignored) { } if (whole) shoots.delete(id); else if (!still.isEmpty()) new File(shoots.dir(id), "stills/" + Shoots.safe(still)).delete(); ev("removed", obj("id", id, "whole", whole)); }); }
        @JavascriptInterface public String driveName() { return movies.name(drive()); }
        @JavascriptInterface public void pickDrive() { ui.post(() -> { try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), PICK_DRIVE); } catch (ActivityNotFoundException e) { ev("drive", obj("error", "This phone has no file picker.")); } }); }
        @JavascriptInterface public void carry(String folder, String items, boolean move) { try { String n = folder.replaceAll("[^\\p{L}\\p{N} ._-]", " ").replaceAll("\\s+", " ").trim(); movies.copy(drive(), n.isEmpty() ? "Shoot" : n, new JSONArray(items), move); } catch (JSONException e) { ev("copy", obj("end", true, "done", 0, "failed", 1, "error", "")); } }
        @JavascriptInterface public void stopCopy() { movies.cancel(); }
        @JavascriptInterface public void play(String u) { ui.post(() -> { try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(u), "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); } catch (Exception e) { ev("drive", obj("error", "This take cannot be opened now.")); } }); }
        @JavascriptInterface public void send(String uris) { ui.post(() -> { try { JSONArray a = new JSONArray(uris); ArrayList<Uri> l = new ArrayList<>(); for (int i = 0; i < a.length(); i++) l.add(Uri.parse(a.getString(i))); if (l.isEmpty()) return; Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("video/mp4").putParcelableArrayListExtra(Intent.EXTRA_STREAM, l).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); ClipData c = ClipData.newRawUri("", l.get(0)); for (int k = 1; k < l.size(); k++) c.addItem(new ClipData.Item(l.get(k))); i.setClipData(c); startActivity(Intent.createChooser(i, null)); } catch (Exception e) { ev("drive", obj("error", "This take cannot be opened now.")); } }); }
        @JavascriptInterface public void still(String id, String f) { eng.still(new File(shoots.dir(id), "stills/" + Shoots.safe(f))); }
        @JavascriptInterface public String stillUrl(String id, String f) { return HOST + "still/" + Shoots.safe(id) + "/" + Shoots.safe(f); }
        @JavascriptInterface public void settings(String j) { ui.post(() -> { try { set = new JSONObject(j); } catch (JSONException e) { return; } getPreferences(0).edit().putString("settings", j).apply(); turning(); eng.curve(set.optString("curve"), set.optString("range")); useLut(null); if (client != null) client.name(set.optString("name")); if (!set.optBoolean("control") && ptp != null) ptp.end(); scanUsb(); ev("source", source()); }); }
        @JavascriptInterface public String luts() { String[] l = MainActivity.this.luts().list(); if (l == null) l = new String[0]; Arrays.sort(l); return new JSONArray(Arrays.asList(l)).toString(); }
        @JavascriptInterface public void pickLut() { ui.post(() -> { try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_LUT); } catch (ActivityNotFoundException e) { ev("lut", obj("error", "This phone has no file picker.")); } }); }
        @JavascriptInterface public void scan() { sendId = null; ui.post(() -> Scan.start(MainActivity.this)); }
        @JavascriptInterface public void sendBack(String id) { sendId = id; ui.postDelayed(() -> Scan.start(MainActivity.this), 900); }
        @JavascriptInterface public void share(String id, String kind) { new Thread(() -> { try { File o = new File(getCacheDir(), "share"); o.mkdirs(); File[] old = o.listFiles(); if (old != null) for (File f : old) f.delete(); JSONObject j = new JSONObject(shoots.load(id)); String n = j.optString("project").replaceAll("[^\\p{L}\\p{N} ._-]", " ").replaceAll("\\s+", " ").trim(); if (n.isEmpty()) n = "Shoot"; if (n.length() > 60) n = n.substring(0, 60).trim(); ArrayList<Uri> u = new ArrayList<>();
            if (kind.equals("studio")) { File f = new File(o, n + " - results.zip"); try (OutputStream s = new FileOutputStream(f)) { shoots.exportWrap(id, pdf(id), s); } u.add(Files.uri(f)); } else { byte[] p = pdf(id); if (p != null) { File f = new File(o, n + " - report.pdf"); Shoots.write(f, p); u.add(Files.uri(f)); } File f = new File(o, n + " - markers.edl"); Shoots.write(f, Edl.markers(j).getBytes("UTF-8")); u.add(Files.uri(f)); }
            Intent i = u.size() == 1 ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, u.get(0)) : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, u); i.setType(kind.equals("studio") ? "application/zip" : "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); ClipData c = ClipData.newRawUri("", u.get(0)); for (int k = 1; k < u.size(); k++) c.addItem(new ClipData.Item(u.get(k))); i.setClipData(c); ui.post(() -> startActivity(Intent.createChooser(i, null))); } catch (Exception e) { android.util.Log.e("Eiger", "share", e); ev("sent", obj("ok", false, "error", "The report could not be made.")); } }).start(); }
        @JavascriptInterface public String info() { return "Eiger Monitor " + Compat.version(MainActivity.this) + ", " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + "\n" + eng.info() + (ptp != null ? "\n" + ptp.info() : lastCam.isEmpty() ? "" : "\nEarlier. " + lastCam) + usbList() + (sound.info.isEmpty() ? "" : "\n" + sound.info); }
        @JavascriptInterface public void copy(String t) { ui.post(() -> ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Eiger Monitor", t))); }
        @JavascriptInterface public void buzz(int ms) { Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE); if (v != null && v.hasVibrator()) v.vibrate(ms); }
        @JavascriptInterface public double clip() { return eng.sense.clip; }
        @JavascriptInterface public void quit() { ui.post(() -> finish()); }
    }
}
