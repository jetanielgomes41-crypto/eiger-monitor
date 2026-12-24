package com.eigervisuals.monitor;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.*;
/** Google's own code scanner: no camera permission, and the app only gets the text of the code. */
final class Scan {
    static void start(MainActivity a) {
        GmsBarcodeScannerOptions o = new GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build();
        GmsBarcodeScanning.getClient(a, o).startScan().addOnSuccessListener(b -> a.got(b.getRawValue())).addOnFailureListener(e -> a.ev("pack", MainActivity.obj("error", "The scanner is not ready. Try again in a minute, or send the file another way.")));
    }
}
