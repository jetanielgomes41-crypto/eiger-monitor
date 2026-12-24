package com.eigervisuals.monitor;
import android.media.*;
import android.os.Build;
/** Listens to the sound that comes with the picture while a take runs. Looks for two problems, and hands the sound on when the phone records. */
final class Sound {
    interface Out { void problem(String t); }
    private volatile Object run; private final Out out; private final AudioManager am; volatile String info = "";
    Sound(AudioManager a, Out o) { am = a; out = o; }
    static AudioDeviceInfo usb(AudioManager a) { if (Build.VERSION.SDK_INT >= 23) for (AudioDeviceInfo d : a.getDevices(AudioManager.GET_DEVICES_INPUTS)) if (d.getType() == AudioDeviceInfo.TYPE_USB_DEVICE || d.getType() == 22) return d; return null; }
    /** returns "" or the problem heard so far */
    static final class Judge {
        private int clip, run; private long heard, total; private double peak;
        String push(short[] b, int n, int rate) { double s = 0; for (int i = 0; i < n; i++) { int v = Math.abs((int) b[i]); s += (double) v * v; peak = Math.max(peak, v); if (v >= 32600) { if (++run == 3) clip++; } else run = 0; } total += n; double rms = Math.sqrt(s / Math.max(1, n)); if (rms > 26) heard += n; return clip >= 3 ? "The sound clipped." : total > rate * 3L && heard < total / 50 ? "No sound from the camera." : ""; }
    }
    interface Pcm { void pcm(short[] b, int n, int rate, int ch); }
    /** sink: the recorder, or null. Without sound over USB the recorder gets the phone's own microphone. */
    void start(Pcm sink, boolean judge) {
        AudioDeviceInfo d = usb(am); if ((d == null && sink == null) || run != null) return; final Object me = new Object(); run = me;
        th = new Thread(() -> { AudioRecord r = null; try { int rate = 48000, ch = AudioFormat.CHANNEL_IN_STEREO, n = Math.max(9600, AudioRecord.getMinBufferSize(rate, ch, AudioFormat.ENCODING_PCM_16BIT)); r = new AudioRecord(d != null ? 9 /* UNPROCESSED */ : MediaRecorder.AudioSource.CAMCORDER, rate, ch, AudioFormat.ENCODING_PCM_16BIT, n * 2); if (d != null) r.setPreferredDevice(d); r.startRecording(); short[] b = new short[4800]; Judge j = new Judge(); String last = "";
            while (run == me) { int k = r.read(b, 0, b.length); if (k <= 0) { if (k < 0) info = "sound: " + k; break; } if (sink != null) sink.pcm(b, k, rate, 2); if (!judge || d == null) continue; String t = j.push(b, k, rate * 2); if (!t.isEmpty() && !t.equals(last)) { last = t; out.problem(t); } } info = d == null ? "sound from the phone" : "sound from USB"; } catch (Exception e) { info = "sound: " + e; } finally { synchronized (Sound.this) { if (run == me) run = null; } if (r != null) try { r.release(); } catch (Exception ignored) { } } }, "sound"); th.start();
    }
    private Thread th;
    void stop() { synchronized (this) { run = null; } Thread t = th; if (t != null && t != Thread.currentThread()) try { t.join(1500); } catch (InterruptedException ignored) { } }
}
