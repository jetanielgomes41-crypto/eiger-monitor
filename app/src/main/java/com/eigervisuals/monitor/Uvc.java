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
    static native long[] counts(long h);
}
