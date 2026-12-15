package com.nasser.tali;

import android.app.Dialog;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Calendar;
import org.json.JSONArray;
import org.json.JSONObject;

public class OverlayService extends Service {
    private static final String[] TN = {"teal", "gold", "emerald", "ivory", "sage", "sand"};
    private static final int[][] TC = {
        {0x175066, 0x0A2230, 0xFFFFFFFF}, {0x342A16, 0x0C0904, 0xFFF5EFE0},
        {0x0E6042, 0x031A12, 0xFFFFFFFF}, {0xFFFFFF, 0xF0EBDE, 0xFF14323B},
        {0xFFFFFF, 0xE2ECE0, 0xFF17322A}, {0xFFFAF0, 0xECE0C8, 0xFF3A2B1A}};

    private Dialog dialog;
    private QuranRepo repo;
    private SharedPreferences sp;
    private TextView head, ayah, part, hint;
    private ScrollView scroll;
    private LinearLayout row;
    private IconButton heart;
    private int shown, fg;
    private boolean report, building;

    @Override
    public IBinder onBind(Intent i) { return null; }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String ai(int n) {
        StringBuilder sb = new StringBuilder();
        for (char ch : String.valueOf(n).toCharArray()) sb.append((char) ('\u0660' + (ch - '0')));
        return sb.toString();
    }

    private String dkey(int off) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, -off);
        return c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1) + "-" + c.get(Calendar.DAY_OF_MONTH);
    }

    private int count(int off) {
        try { return new JSONObject(sp.getString("days", "{}")).optInt(dkey(off), 0); }
        catch (Exception e) { return 0; }
    }

    private boolean isFav(int i) {
        try {
            JSONArray a = new JSONArray(sp.getString("favs", "[]"));
            for (int k = 0; k < a.length(); k++) if (a.getInt(k) == i) return true;
        } catch (Exception e) { /* ignore */ }
        return false;
    }

    private void toggleFav(int i) {
        try {
            JSONArray a = new JSONArray(sp.getString("favs", "[]")), b = new JSONArray();
            boolean f = false;
            for (int k = 0; k < a.length(); k++) {
                if (a.getInt(k) == i) f = true; else b.put(a.getInt(k));
            }
            if (!f) b.put(i);
            sp.edit().putString("favs", b.toString()).apply();
            heart.setOn(!f);
        } catch (Exception e) { /* ignore */ }
    }

    private String text(int i) {
        String t = repo.texts.get(i), bm = repo.texts.get(0);
        if (i > 0 && repo.ayas.get(i) == 1 && repo.suras.get(i) != 1 && t.startsWith(bm + " "))
            t = t.substring(bm.length() + 1);
        return t;
    }

    private void show(int idx) {
        if (repo.size() == 0) {
            head.setText("تالي");
            ayah.setText("لم أجد ملف المصحف (quran.txt)");
            ayah.setTextSize(20);
            return;
        }
        if (idx < 0) idx = repo.size() - 1;
        if (idx >= repo.size()) idx = 0;
        shown = idx;
        head.setText(repo.header(idx));
        part.setText(repo.partLine(idx));
        String t = text(idx);
        ayah.setText(t);
        ayah.setTextSize(t.length() > 200 ? 20 : (t.length() > 100 ? 23 : 27));
        scroll.scrollTo(0, 0);
        heart.setOn(isFav(idx));
    }

    private void slide(int d) {
        show(shown + d);
        hint.setVisibility(View.GONE);
        ayah.setAlpha(0f);
        ayah.setTranslationX(-d * dp(30));
        ayah.animate().alpha(1f).translationX(0).setDuration(260).start();
    }

    private void showReport() {
        report = true;
        head.setText("تقرير أمس");
        ayah.setText(ai(count(1)) + " آية");
        ayah.setTextSize(36);
        part.setText("آيات أمس");
        hint.setVisibility(View.GONE);
        for (int i = 0; i < row.getChildCount(); i++)
            row.getChildAt(i).setVisibility(i == 1 ? View.VISIBLE : View.GONE);
    }

    private void endReport() {
        report = false;
        sp.edit().putString("repDay", dkey(0)).apply();
        for (int i = 0; i < row.getChildCount(); i++) row.getChildAt(i).setVisibility(View.VISIBLE);
        show(sp.getInt("current", 0));
    }

    private View btn(int type, boolean filled, String desc, Runnable r) {
        IconButton b = new IconButton(this, type, filled, fg);
        b.setContentDescription(desc);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(50), dp(50));
        p.setMargins(dp(5), 0, dp(5), 0);
        b.setLayoutParams(p);
        b.setOnClickListener(v -> r.run());
        if (type == IconButton.HEART) heart = b;
        return b;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (dialog != null || building) return START_NOT_STICKY;
        building = true;
        repo = QuranRepo.get(this);
        sp = getSharedPreferences("tali_prefs", MODE_PRIVATE);
        if (TaliAccess.ready() && sp.getInt("blur", 30) > 0) {
            new Handler(Looper.getMainLooper()).postDelayed(() ->
                TaliAccess.shot(b -> new Handler(Looper.getMainLooper()).post(() -> {
                    try { build(b); } catch (Exception e) { building = false; }
                })), 300);
        } else {
            try { build(null); } catch (Exception e) { building = false; }
        }
        return START_NOT_STICKY;
    }

    private void build(Bitmap shot) {
        if (dialog != null) return;
        int transparency = sp.getInt("transparency", 60);
        int blurPct = sp.getInt("blur", 30);
        int position = sp.getInt("position", 50);
        String th = sp.getString("theme", "teal");
        int ti = 0;
        for (int i = 0; i < TN.length; i++) if (TN[i].equals(th)) ti = i;
        int c1 = TC[ti][0], c2 = TC[ti][1];
        fg = TC[ti][2];

        boolean real = shot != null && Build.VERSION.SDK_INT >= 31;
        float op = 1f - transparency / 100f;
        if (!real) op = Math.max(op, 0.8f);
        int a = Math.round(255 * op);

        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) { return true; }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null || report) return false;
                float dx = e2.getX() - e1.getX(), dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > dp(60) && Math.abs(dx) > Math.abs(dy)) {
                    slide(dx > 0 ? 1 : -1);
                    return true;
                }
                if (dy < -dp(70) && Math.abs(dy) > Math.abs(dx)) {
                    stopSelf();
                    return true;
                }
                return false;
            }
        });
        LinearLayout card = new LinearLayout(this) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent e) {
                gd.onTouchEvent(e);
                return super.dispatchTouchEvent(e);
            }
        };
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(22), dp(20), dp(22), dp(18));
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{(a << 24) | c1, (a << 24) | c2});
        base.setCornerRadius(dp(30));
        base.setStroke(dp(1), ((int) (255 * (0.14f + 0.3f * op)) << 24) | (fg & 0xFFFFFF));
        int sa = (int) (255 * (0.05f + 0.2f * op));
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{(sa << 24) | 0xFFFFFF, ((sa / 5) << 24) | 0xFFFFFF, 0x00FFFFFF});
        sheen.setCornerRadius(dp(30));
        Drawable bg = new LayerDrawable(new Drawable[]{base, sheen});

        head = new TextView(this);
        head.setTextSize(13);
        head.setTextColor(fg);
        head.setPadding(dp(16), dp(5), dp(16), dp(5));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(20));
        pill.setStroke(dp(1), (0x66 << 24) | (fg & 0xFFFFFF));
        head.setBackground(pill);

        ayah = new TextView(this);
        ayah.setTextColor(fg);
        ayah.setGravity(Gravity.CENTER);
        ayah.setTypeface(Typeface.SERIF);
        ayah.setLineSpacing(0f, 1.45f);
        scroll = new MaxHeightScrollView(this);
        scroll.addView(ayah);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(16);

        part = new TextView(this);
        part.setTextSize(13);
        part.setTextColor((0xB3 << 24) | (fg & 0xFFFFFF));
        part.setGravity(Gravity.CENTER);
        hint = new TextView(this);
        hint.setTextSize(11);
        hint.setTextColor((0x80 << 24) | (fg & 0xFFFFFF));
        hint.setGravity(Gravity.CENTER);
        hint.setText("اسحب يميناً ويساراً للتنقل بين الآيات");
        int hn = sp.getInt("hintN", 0);
        if (hn >= 3) hint.setVisibility(View.GONE); else sp.edit().putInt("hintN", hn + 1).apply();

        row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.addView(btn(IconButton.NEXT, false, "الآية التالية", () -> slide(1)));
        row.addView(btn(IconButton.CHECK, true, "تم", () -> {
            if (report) { endReport(); return; }
            int next = shown + 1;
            if (next >= repo.size()) next = 0;
            sp.edit().putInt("current", next).apply();
            stopSelf();
        }));
        row.addView(btn(IconButton.CLOCK, false, "تأجيل", () -> stopSelf()));
        row.addView(btn(IconButton.HEART, false, "تفضيل", () -> toggleFav(shown)));
        row.addView(btn(IconButton.PREV, false, "الآية السابقة", () -> slide(-1)));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = dp(16);

        card.addView(head, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        card.addView(scroll, sLp);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = dp(10);
        card.addView(part, pLp);
        card.addView(hint, pLp);
        card.addView(row, rLp);

        if (sp.contains("days") && !dkey(0).equals(sp.getString("repDay", ""))) showReport();
        else show(sp.getInt("current", 0) < repo.size() ? sp.getInt("current", 0) : 0);

        card.setBackground(bg);
        FrameLayout root = new FrameLayout(this);
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(30));
            }
        });
        root.setClipToOutline(true);
        ImageView iv = null;
        float scale = 4f;
        if (real) {
            Bitmap small = Bitmap.createScaledBitmap(shot, Math.max(1, shot.getWidth() / 4),
                Math.max(1, shot.getHeight() / 4), true);
            scale = (float) shot.getWidth() / small.getWidth();
            iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.MATRIX);
            iv.setImageBitmap(small);
            float rad = Math.max(1f, blurPct * 0.4f * getResources().getDisplayMetrics().density);
            iv.setRenderEffect(RenderEffect.createBlurEffect(rad, rad, Shader.TileMode.CLAMP));
            root.addView(iv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        root.addView(card, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        dialog = new Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setContentView(root);
        Window w = dialog.getWindow();
        w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        w.setDimAmount(0f);
        w.setFormat(PixelFormat.TRANSLUCENT);
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        int room = getResources().getDisplayMetrics().heightPixels - dp(320);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.y = Math.max(0, Math.round(room * position / 100f));
        w.setAttributes(lp);
        w.setLayout(getResources().getDisplayMetrics().widthPixels - dp(32),
            WindowManager.LayoutParams.WRAP_CONTENT);
        dialog.show();
        final ImageView fiv = iv;
        final float fsc = scale;
        if (fiv != null) {
            root.post(() -> {
                int[] loc = new int[2];
                root.getLocationOnScreen(loc);
                Matrix m = new Matrix();
                m.postScale(fsc, fsc);
                m.postTranslate(-loc[0], -loc[1]);
                fiv.setImageMatrix(m);
            });
        }
        building = false;
    }

    @Override
    public void onDestroy() {
        building = false;
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
        super.onDestroy();
    }

    private static class MaxHeightScrollView extends ScrollView {
        MaxHeightScrollView(Context c) { super(c); }

        @Override
        protected void onMeasure(int w, int h) {
            int max = (int) (getResources().getDisplayMetrics().heightPixels * 0.35f);
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
        }
    }

    private static class IconButton extends View {
        static final int CHECK = 0, CLOCK = 1, NEXT = 2, PREV = 3, HEART = 4;
        private final int type, fg;
        private final boolean filled;
        private boolean on;
        private final float d;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconButton(Context c, int type, boolean filled, int fg) {
            super(c);
            this.type = type;
            this.filled = filled;
            this.fg = fg;
            this.d = c.getResources().getDisplayMetrics().density;
        }

        void setOn(boolean v) { on = v; invalidate(); }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - 2 * d;
            int rgb = fg & 0xFFFFFF;
            if (filled) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(fg);
                canvas.drawCircle(cx, cy, r, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((0x1F << 24) | rgb);
                canvas.drawCircle(cx, cy, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * d);
                paint.setColor((0x66 << 24) | rgb);
                canvas.drawCircle(cx, cy, r, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.3f * d);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(filled ? ((fg == 0xFFFFFFFF) ? 0xFF0A2230 : 0xFFFFFFFF) : fg);
            float s = r * 0.42f;
            if (type == CHECK) {
                canvas.drawLine(cx - s, cy, cx - s * 0.3f, cy + s * 0.7f, paint);
                canvas.drawLine(cx - s * 0.3f, cy + s * 0.7f, cx + s, cy - s * 0.7f, paint);
            } else if (type == CLOCK) {
                canvas.drawCircle(cx, cy, s * 1.2f, paint);
                canvas.drawLine(cx, cy, cx, cy - s * 0.7f, paint);
                canvas.drawLine(cx, cy, cx + s * 0.55f, cy + s * 0.3f, paint);
            } else if (type == NEXT) {
                canvas.drawLine(cx + s * 0.5f, cy - s, cx - s * 0.5f, cy, paint);
                canvas.drawLine(cx - s * 0.5f, cy, cx + s * 0.5f, cy + s, paint);
            } else if (type == PREV) {
                canvas.drawLine(cx - s * 0.5f, cy - s, cx + s * 0.5f, cy, paint);
                canvas.drawLine(cx + s * 0.5f, cy, cx - s * 0.5f, cy + s, paint);
            } else {
                float k = r * 0.5f;
                Path p = new Path();
                p.moveTo(cx, cy + k);
                p.cubicTo(cx - k * 2f, cy - k * 0.1f, cx - k * 0.9f, cy - k * 1.6f, cx, cy - k * 0.6f);
                p.cubicTo(cx + k * 0.9f, cy - k * 1.6f, cx + k * 2f, cy - k * 0.1f, cx, cy + k);
                if (on) paint.setStyle(Paint.Style.FILL_AND_STROKE);
                canvas.drawPath(p, paint);
            }
        }
    }
}
