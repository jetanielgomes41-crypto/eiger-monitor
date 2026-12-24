package com.eigervisuals.monitor;
import java.nio.ByteBuffer;
/** The native side of the USB video input. See cpp/uvcin.c. */
final class Uvc {
    interface Cb { void onFrame(); }
    static { System.loadLibrary("uvcin"); }
    static native long open(int fd, Cb cb);
    static native String formats(long h);
    static native int start(long h, int fmt, int w, int hh, int fps, ByteBuffer[] bufs);
    static native void stop(long h);
    static native void close(long h);
    static native long take(long h);
    /** what the camera says it can do, UVC 1.5 camera terminal bits, and the focus and metering region */
    static native long can(long h);
    static native long[] ctl(long h, int what);
    static native int setCtl(long h, int what, long v, boolean manual);
    static native int region(long h, float x, float y);
    static native long[] counts(long h);
}
