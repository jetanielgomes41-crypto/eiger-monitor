package com.eigervisuals.monitor;
import android.app.Presentation;
import android.content.Context;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
/** A monitor or TV on the phone's USB-C port shows only the clean picture and the name. */
final class ClientScreen extends Presentation {
    private final Engine e; private String name; private TextView t;
    ClientScreen(Context c, Display d, Engine e, String name) { super(c, d); this.e = e; this.name = name; }
    @Override protected void onCreate(Bundle b) { super.onCreate(b); FrameLayout f = new FrameLayout(getContext()); f.setBackgroundColor(Color.BLACK); SurfaceView v = new SurfaceView(getContext()); f.addView(v); v.getHolder().addCallback(new SurfaceHolder.Callback() { public void surfaceCreated(SurfaceHolder h) { } public void surfaceChanged(SurfaceHolder h, int k, int w, int hh) { e.surface(1, h.getSurface(), w, hh); } public void surfaceDestroyed(SurfaceHolder h) { e.gone(1); } });
        t = new TextView(getContext()); t.setTextColor(0xe6ffffff); t.setTextSize(18); t.setTypeface(Typeface.createFromAsset(getContext().getAssets(), "fonts/ProstoOne-Regular.ttf")); t.setShadowLayer(8, 0, 0, 0x99000000); t.setText(name); FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END); p.setMargins(0, 0, 40, 30); f.addView(t, p); setContentView(f); }
    void name(String n) { name = n; if (t != null) t.setText(n); }
}
