package com.nasser.tali;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;

public class MainActivity extends Activity {
    private WebView web;
    private SharedPreferences sp;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("tali_prefs", MODE_PRIVATE);
        getWindow().getDecorView().setSystemUiVisibility(0);
        if (Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF04131C);
        web = new WebView(this);
        web.setBackgroundColor(0xFF04131C);
        WebSettings st = web.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!"appassets.local".equals(u.getHost())) return null;
                String p = u.getPath();
                if (p == null || p.equals("/")) p = "/index.html";
                try {
                    InputStream in = getAssets().open(p.substring(1));
                    String mime = p.endsWith(".html") ? "text/html"
                        : p.endsWith(".xml") ? "text/xml" : "text/plain";
                    return new WebResourceResponse(mime, "UTF-8", in);
                } catch (Exception e) {
                    return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                        new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
                }
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        root.addView(web, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener((v, i) -> {
            v.setPadding(0, i.getSystemWindowInsetTop(), 0, i.getSystemWindowInsetBottom());
            return i;
        });
        setContentView(root);
        root.requestApplyInsets();
        web.loadUrl("https://appassets.local/index.html");
    }

    private void startWatch() {
        if (sp.getBoolean("enabled", false) && Settings.canDrawOverlays(this)) {
            try {
                startForegroundService(new Intent(this, WatchService.class));
            } catch (Exception e) {
                // ignore
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        startWatch();
        web.evaluateJavascript("window.onShow&&window.onShow()", null);
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.onBack?window.onBack():false", v -> {
            if (!"true".equals(v)) finish();
        });
    }

    private class Bridge {
        @JavascriptInterface
        public String get(String k) {
            Object o = sp.getAll().get(k);
            return o == null ? null : String.valueOf(o);
        }

        @JavascriptInterface
        public void setStr(String k, String v) { sp.edit().putString(k, v).apply(); }

        @JavascriptInterface
        public void setInt(String k, int v) { sp.edit().putInt(k, v).apply(); }

        @JavascriptInterface
        public String status() {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return String.format("{\"overlay\":%b,\"enabled\":%b,\"battery\":%b}",
                Settings.canDrawOverlays(MainActivity.this),
                sp.getBoolean("enabled", false),
                pm.isIgnoringBatteryOptimizations(getPackageName()));
        }

        @JavascriptInterface
        public void requestOverlay() {
            runOnUiThread(() -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));
        }

        @JavascriptInterface
        public void requestBattery() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    // ignore
                }
            });
        }

        @JavascriptInterface
        public void setEnabled(boolean on) {
            sp.edit().putBoolean("enabled", on).apply();
            runOnUiThread(() -> {
                if (on) startWatch();
                else stopService(new Intent(MainActivity.this, WatchService.class));
            });
        }

        @JavascriptInterface
        public String blurMode() {
            return TaliAccess.ready() ? "real" : "none";
        }

        @JavascriptInterface
        public void openAccess() {
            runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        }

        @JavascriptInterface
        public void testCard() {
            runOnUiThread(() -> {
                moveTaskToBack(true);
                new android.os.Handler().postDelayed(() -> {
                    try {
                        stopService(new Intent(MainActivity.this, OverlayService.class));
                        startService(new Intent(MainActivity.this, OverlayService.class));
                    } catch (Exception e) {
                        // ignore
                    }
                }, 700);
            });
        }

        @JavascriptInterface
        public void testReport() {
            sp.edit().remove("repDay").putString("days", sp.getString("days", "{}")).apply();
            testCard();
        }

        @JavascriptInterface
        public void saveImage(String b64) {
            try {
                byte[] d = Base64.decode(b64, Base64.DEFAULT);
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, "tali_" + System.currentTimeMillis() + ".png");
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Tali");
                Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                try (OutputStream o = getContentResolver().openOutputStream(u)) {
                    o.write(d);
                }
            } catch (Exception e) {
                // ignore
            }
        }

        @JavascriptInterface
        public void share(String text) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            runOnUiThread(() -> startActivity(Intent.createChooser(i, null)));
        }

        @JavascriptInterface
        public void shareImage(String b64) {
            try {
                byte[] d = Base64.decode(b64, Base64.DEFAULT);
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, "tali_" + System.currentTimeMillis() + ".png");
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Tali");
                Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                try (OutputStream o = getContentResolver().openOutputStream(u)) {
                    o.write(d);
                }
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("image/png");
                i.putExtra(Intent.EXTRA_STREAM, u);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runOnUiThread(() -> startActivity(Intent.createChooser(i, null)));
            } catch (Exception e) {
                // ignore
            }
        }
    }
}
