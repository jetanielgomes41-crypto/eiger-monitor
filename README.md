# Eiger Monitor

Turns an Android phone into a camera monitor that sets itself up. By [Eiger Visuals](https://www.eigervisuals.com).

**You need** an Android 8 or newer phone or tablet with USB-C, an HDMI capture adapter that says "UVC" or "no driver needed" (USB 3 is best), and an HDMI cable.

**Install:** download the APK from [Releases](../../releases), open it on the phone and allow the install.

**Use:** open a shoot from Production Studio or tap a preset. Swipe left or right for a tool, up for the shotlist, down for the client view. Double tap returns to the picture. Hold the red button, or press a volume key, to record.

## How it is built
- `app/src/main/assets/ui`: the screens. `assets/shaders`: the picture tools. Both also run in a browser for testing (`tools/web`).
- `app/src/main/java`: the phone side. `AutoSense.java` notices focus and exposure changes from the picture.
- `app/src/main/cpp`: USB video, with [libusb](https://libusb.info) (LGPL 2.1, a separate shared library) and [libuvc](https://github.com/libuvc/libuvc) (BSD).
- Fujifilm codes come from the open source projects libfuji and libgphoto2.
- Fonts: Prosto One, Catamaran and Carlito, all under the SIL Open Font License.
