package com.nasser.tali;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import java.util.function.Consumer;

public class TaliAccess extends AccessibilityService {
    private static TaliAccess inst;

    @Override
    protected void onServiceConnected() { inst = this; }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) { }

    @Override
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(Intent i) {
        inst = null;
        return super.onUnbind(i);
    }

    public static boolean ready() {
        return inst != null && Build.VERSION.SDK_INT >= 31;
    }

    public static void shot(Consumer<Bitmap> cb) {
        if (!ready()) { cb.accept(null); return; }
        try {
            inst.takeScreenshot(Display.DEFAULT_DISPLAY, inst.getMainExecutor(),
                new TakeScreenshotCallback() {
                    @Override
                    public void onSuccess(ScreenshotResult r) {
                        Bitmap out = null;
                        try {
                            HardwareBuffer hb = r.getHardwareBuffer();
                            Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                            if (hw != null) out = hw.copy(Bitmap.Config.ARGB_8888, false);
                            hb.close();
                        } catch (Exception e) {
                            out = null;
                        }
                        cb.accept(out);
                    }

                    @Override
                    public void onFailure(int code) { cb.accept(null); }
                });
        } catch (Exception e) {
            cb.accept(null);
        }
    }
}
