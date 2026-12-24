package com.eigervisuals.monitor;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.*;
/** Google's own code scanner: no camera permission, and the app only gets the text of the code. */
final class Scan {
    /** The scanner is a part of Google Play services that is fetched once. Asked for at the first start, at home, so it is there on set. */
    static void prepare(MainActivity a) {
        try { com.google.android.gms.common.moduleinstall.ModuleInstall.getClient(a).installModules(com.google.android.gms.common.moduleinstall.ModuleInstallRequest.newBuilder().addApi(GmsBarcodeScanning.getClient(a)).build()); } catch (Exception e) { android.util.Log.w("Eiger", "scanner", e); }
    }
    static void start(MainActivity a) {
        GmsBarcodeScannerOptions o = new GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build();
        GmsBarcodeScanning.getClient(a, o).startScan().addOnSuccessListener(b -> a.got(b.getRawValue())).addOnFailureListener(e -> a.ev("pack", MainActivity.obj("error", "The scanner is not ready. Try again in a minute, or send the file another way.")));
    }
}
