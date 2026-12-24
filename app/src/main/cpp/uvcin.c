/* The bridge between a USB capture adapter and the app. libuvc does the USB work; this keeps only the newest frame. */
#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include "libusb.h"
#include "libuvc/libuvc.h"

typedef struct {
  uvc_context_t *ctx; uvc_device_handle_t *dev; uvc_stream_ctrl_t ctrl; int streaming;
  uint8_t *buf[3]; jobject ref[3]; size_t cap;
  int latest, inuse; size_t len[3]; long frames, late, bad; size_t want;
  pthread_mutex_t m; JavaVM *vm; jobject cb; jmethodID onFrame;
} In;

static void on_frame(uvc_frame_t *f, void *p) {
  In *s = p;
  pthread_mutex_lock(&s->m);
  int w = 0; while (w == s->latest || w == s->inuse) w++;        /* one of the three is always free */
  pthread_mutex_unlock(&s->m);
  if (!f->data_bytes || f->data_bytes > s->cap || (s->want && f->data_bytes < s->want)) { s->bad++; return; }   /* half a frame is never shown */
  memcpy(s->buf[w], f->data, f->data_bytes);
  pthread_mutex_lock(&s->m);
  if (s->latest >= 0) s->late++;
  s->len[w] = f->data_bytes; s->latest = w; s->frames++;
  pthread_mutex_unlock(&s->m);
  JNIEnv *e; int att = 0;
  if ((*s->vm)->GetEnv(s->vm, (void **)&e, JNI_VERSION_1_6) != JNI_OK) {
#ifdef __ANDROID__
    if ((*s->vm)->AttachCurrentThread(s->vm, &e, NULL) != JNI_OK) return;
#else
    if ((*s->vm)->AttachCurrentThread(s->vm, (void **)&e, NULL) != JNI_OK) return;
#endif
    att = 1;
  }
  (*e)->CallVoidMethod(e, s->cb, s->onFrame);
  if ((*e)->ExceptionCheck(e)) (*e)->ExceptionClear(e);
  if (att) (*s->vm)->DetachCurrentThread(s->vm);
}

JNIEXPORT jlong JNICALL Java_com_eigervisuals_monitor_Uvc_open(JNIEnv *e, jclass c, jint fd, jobject cb) {
  In *s = calloc(1, sizeof *s);
  s->latest = s->inuse = -1; pthread_mutex_init(&s->m, NULL);
  (*e)->GetJavaVM(e, &s->vm); s->cb = (*e)->NewGlobalRef(e, cb);
  s->onFrame = (*e)->GetMethodID(e, (*e)->GetObjectClass(e, cb), "onFrame", "()V");
  libusb_set_option(NULL, LIBUSB_OPTION_NO_DEVICE_DISCOVERY, NULL);   /* Android hands us the device, scanning is not allowed */
  int r = uvc_init(&s->ctx, NULL);
  if (r == 0) r = uvc_wrap(fd, s->ctx, &s->dev);
  if (r != 0) { if (s->ctx) uvc_exit(s->ctx); (*e)->DeleteGlobalRef(e, s->cb); free(s); return r < 0 ? r : -1; }
  return (jlong)(intptr_t)s;
}

/* "YUY2 1920 1080 60;MJPG 1920 1080 60;..." */
JNIEXPORT jstring JNICALL Java_com_eigervisuals_monitor_Uvc_formats(JNIEnv *e, jclass c, jlong h) {
  In *s = (In *)(intptr_t)h; size_t cap = 65536, n = 0; char *o = malloc(cap); o[0] = 0;
  for (const uvc_format_desc_t *f = uvc_get_format_descs(s->dev); f; f = f->next) {
    char k[5] = {0};
    if (f->bDescriptorSubtype == UVC_VS_FORMAT_MJPEG) strcpy(k, "MJPG");
    else if (f->bDescriptorSubtype == UVC_VS_FORMAT_UNCOMPRESSED) memcpy(k, f->fourccFormat, 4);
    else continue;
    for (int i = 0; i < 4; i++) if (k[i] < 33 || k[i] > 126) k[i] = '_';
    for (const uvc_frame_desc_t *d = f->frame_descs; d; d = d->next) {
      if (d->intervals) { for (const uint32_t *i = d->intervals; *i && n < cap - 64; i++) n += snprintf(o + n, cap - n, "%s %d %d %d;", k, d->wWidth, d->wHeight, (int)((10000000. / *i) + .5)); }
      else if (d->dwMinFrameInterval && n < cap - 64) n += snprintf(o + n, cap - n, "%s %d %d %d;", k, d->wWidth, d->wHeight, (int)((10000000. / d->dwMinFrameInterval) + .5));
    }
  }
  jstring j = (*e)->NewStringUTF(e, o); free(o); return j;
}

static void drop(JNIEnv *e, In *s) { for (int i = 0; i < 3; i++) if (s->ref[i]) { (*e)->DeleteGlobalRef(e, s->ref[i]); s->ref[i] = NULL; } }

JNIEXPORT jint JNICALL Java_com_eigervisuals_monitor_Uvc_start(JNIEnv *e, jclass c, jlong h, jint fmt, jint w, jint hh, jint fps, jobjectArray bufs) {
  In *s = (In *)(intptr_t)h;
  enum uvc_frame_format k = fmt == 0 ? UVC_FRAME_FORMAT_YUYV : fmt == 1 ? UVC_FRAME_FORMAT_NV12 : fmt == 3 ? UVC_FRAME_FORMAT_UYVY : UVC_FRAME_FORMAT_MJPEG;
  int r = uvc_get_stream_ctrl_format_size(s->dev, &s->ctrl, k, w, hh, fps);
  if (r) return r;
  drop(e, s);
  for (int i = 0; i < 3; i++) { jobject b = (*e)->GetObjectArrayElement(e, bufs, i); s->ref[i] = (*e)->NewGlobalRef(e, b); s->buf[i] = (*e)->GetDirectBufferAddress(e, b); s->cap = (*e)->GetDirectBufferCapacity(e, b); }
  s->latest = s->inuse = -1; s->frames = s->late = s->bad = 0;
  s->want = fmt == 2 ? 0 : fmt == 1 ? (size_t)w * hh * 3 / 2 : (size_t)w * hh * 2;
  r = uvc_start_streaming(s->dev, &s->ctrl, on_frame, s, 0);
  s->streaming = r == 0; return r;
}
JNIEXPORT void JNICALL Java_com_eigervisuals_monitor_Uvc_stop(JNIEnv *e, jclass c, jlong h) { In *s = (In *)(intptr_t)h; if (s->streaming) uvc_stop_streaming(s->dev); s->streaming = 0; }
JNIEXPORT void JNICALL Java_com_eigervisuals_monitor_Uvc_close(JNIEnv *e, jclass c, jlong h) {
  In *s = (In *)(intptr_t)h; if (s->streaming) uvc_stop_streaming(s->dev);
  uvc_close(s->dev); uvc_exit(s->ctx); drop(e, s); (*e)->DeleteGlobalRef(e, s->cb); pthread_mutex_destroy(&s->m); free(s);
}
/* newest frame: index | length << 2, or -1 */
JNIEXPORT jlong JNICALL Java_com_eigervisuals_monitor_Uvc_take(JNIEnv *e, jclass c, jlong h) {
  In *s = (In *)(intptr_t)h; jlong r = -1;
  pthread_mutex_lock(&s->m);
  if (s->latest >= 0) { s->inuse = s->latest; s->latest = -1; r = s->inuse | ((jlong)s->len[s->inuse] << 2); }
  pthread_mutex_unlock(&s->m); return r;
}
JNIEXPORT jlongArray JNICALL Java_com_eigervisuals_monitor_Uvc_counts(JNIEnv *e, jclass c, jlong h) {
  In *s = (In *)(intptr_t)h; jlong v[3] = {s->frames, s->late, s->bad}; jlongArray a = (*e)->NewLongArray(e, 3); (*e)->SetLongArrayRegion(e, a, 0, 3, v); return a;
}

/* A camera connected as a webcam may offer controls. Bit 21 is the region of interest: where it focuses and meters. */
JNIEXPORT jlong JNICALL Java_com_eigervisuals_monitor_Uvc_can(JNIEnv *e, jclass c, jlong h) {
  In *s = (In *)(intptr_t)h; const uvc_input_terminal_t *t = uvc_get_camera_terminal(s->dev); return t ? (jlong)t->bmControls : 0;
}
JNIEXPORT jint JNICALL Java_com_eigervisuals_monitor_Uvc_region(JNIEnv *e, jclass c, jlong h, jfloat x, jfloat y) {
  In *s = (In *)(intptr_t)h; const uvc_input_terminal_t *t = uvc_get_camera_terminal(s->dev); if (!t) return -1;
  uint8_t mx[10], d[10]; int r = uvc_get_ctrl(s->dev, t->bTerminalID, 0x14, mx, 10, UVC_GET_MAX); if (r < 10) return r < 0 ? r : -2;
  int bottom = mx[4] | mx[5] << 8, right = mx[6] | mx[7] << 8, w = right / 8, hh = bottom / 8, l = (int)(x * right) - w / 2, tp = (int)(y * bottom) - hh / 2;
  if (l < 0) l = 0; if (tp < 0) tp = 0; if (l + w > right) l = right - w; if (tp + hh > bottom) tp = bottom - hh;
  int v[5] = {tp, l, tp + hh, l + w, (mx[8] | mx[9] << 8) & 0x0008}; for (int i = 0; i < 5; i++) { d[i * 2] = v[i] & 255; d[i * 2 + 1] = v[i] >> 8; }
  return uvc_set_ctrl(s->dev, t->bTerminalID, 0x14, d, 10);
}
/* The lens (0) or the shutter time (1) of a camera that offers it: now, lowest, highest. */
JNIEXPORT jlongArray JNICALL Java_com_eigervisuals_monitor_Uvc_ctl(JNIEnv *e, jclass c, jlong h, jint what) {
  In *s = (In *)(intptr_t)h; jlong v[3] = {0, 0, 0}; const enum uvc_req_code q[3] = {UVC_GET_CUR, UVC_GET_MIN, UVC_GET_MAX};
  for (int i = 0; i < 3; i++) { uint16_t f = 0; uint32_t x = 0; int r = what == 0 ? uvc_get_focus_abs(s->dev, &f, q[i]) : uvc_get_exposure_abs(s->dev, &x, q[i]); if (r < 0) { v[1] = v[2] = r; break; } v[i] = what == 0 ? f : x; }
  jlongArray a = (*e)->NewLongArray(e, 3); (*e)->SetLongArrayRegion(e, a, 0, 3, v); return a;
}
JNIEXPORT jint JNICALL Java_com_eigervisuals_monitor_Uvc_setCtl(JNIEnv *e, jclass c, jlong h, jint what, jlong v, jboolean manual) {
  In *s = (In *)(intptr_t)h; if (manual) { if (what == 0) uvc_set_focus_auto(s->dev, 0); else uvc_set_ae_mode(s->dev, 1); }
  return what == 0 ? uvc_set_focus_abs(s->dev, (uint16_t)v) : uvc_set_exposure_abs(s->dev, (uint32_t)v);
}
