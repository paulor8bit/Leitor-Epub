package com.chatlivro;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.Random;

/** Palette, sizes and small view helpers shared by every screen. */
final class Ui {
    static float density = 1f;
    static boolean dark = true;
    static int BG, HEADER, SURFACE, BUBBLE, TEXT, SUB, ACCENT, ON_ACCENT, CHIP, CHIP_TEXT, DIVIDER, INPUT, RIPPLE, HILITE;

    static final int[][] AVATAR = {
            {0xFF7C5CFF, 0xFF4F8CFF}, {0xFFFF6B8B, 0xFFFF9A62}, {0xFF2EC4B6, 0xFF3A86FF},
            {0xFFF7B32B, 0xFFFF6B35}, {0xFF9B5DE5, 0xFFF15BB5}, {0xFF00B894, 0xFF00CEC9}};

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("cfg", 0);
    }

    static void init(Activity a) {
        density = a.getResources().getDisplayMetrics().density;
        dark = prefs(a).getBoolean("dark", true);
        ON_ACCENT = 0xFFFFFFFF;
        if (dark) {
            BG = 0xFF0E1018; HEADER = 0xFF161925; SURFACE = 0xFF1D2131; BUBBLE = 0xFF232A3D;
            TEXT = 0xFFECEEF6; SUB = 0xFF8B92A8; ACCENT = 0xFF8B6CFF; CHIP = 0xFF262B40;
            CHIP_TEXT = 0xFFC9CDE0; DIVIDER = 0xFF232739; INPUT = 0xFF1F2335; RIPPLE = 0x33FFFFFF;
            HILITE = 0xFF2F2A55;
        } else {
            BG = 0xFFEEF0F6; HEADER = 0xFFFFFFFF; SURFACE = 0xFFFFFFFF; BUBBLE = 0xFFFFFFFF;
            TEXT = 0xFF151827; SUB = 0xFF6B7186; ACCENT = 0xFF6C4DF5; CHIP = 0xFFDCDFEA;
            CHIP_TEXT = 0xFF4A5068; DIVIDER = 0xFFE3E6EE; INPUT = 0xFFF1F2F7; RIPPLE = 0x22000000;
            HILITE = 0xFFE9E3FF;
        }
        a.setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
    }

    static void bars(Activity a, int statusColor) {
        Window w = a.getWindow();
        w.setStatusBarColor(statusColor);
        w.setNavigationBarColor(HEADER);
        View d = w.getDecorView();
        d.setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
    }

    static int dp(float v) {
        return Math.round(v * density);
    }

    static GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    static GradientDrawable corners(int color, float tl, float tr, float br, float bl) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadii(new float[]{dp(tl), dp(tl), dp(tr), dp(tr), dp(br), dp(br), dp(bl), dp(bl)});
        return g;
    }

    static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    static Drawable ripple(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE), content,
                content == null ? null : round(0xFFFFFFFF, 999));
    }

    static TextView text(Context c, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        return t;
    }

    /** Round icon button; bg 0 means transparent with borderless ripple. */
    static ImageView iconButton(Context c, int icon, int iconColor, int bg, int padDp) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(new Icon(icon, iconColor));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp));
        if (bg == 0) v.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE), null, null));
        else v.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE), oval(bg), null));
        v.setClickable(true);
        return v;
    }

    static int[] avatarColors(String seed) {
        int h = seed == null ? 0 : seed.hashCode();
        return AVATAR[Math.abs(h % AVATAR.length)];
    }

    static String initials(String title) {
        if (title == null) return "?";
        String[] w = title.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String s : w) {
            if (s.isEmpty()) continue;
            int cp = s.codePointAt(0);
            if (!Character.isLetterOrDigit(cp)) continue;
            sb.appendCodePoint(Character.toUpperCase(cp));
            if (sb.length() >= 2) break;
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }

    /** Subtle repeating dot pattern for the chat wallpaper. */
    static Drawable wallpaper() {
        int s = dp(64);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(BG);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(dark ? 0x0FFFFFFF : 0x0D000000);
        Random r = new Random(3);
        for (int i = 0; i < 6; i++) {
            c.drawCircle(r.nextInt(s), r.nextInt(s), dp(1 + r.nextInt(3)), p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.2f));
        c.drawCircle(s * 0.7f, s * 0.3f, dp(5), p);
        BitmapDrawable d = new BitmapDrawable(null, b);
        d.setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        return d;
    }

    static String readingTime(int words, int wpm) {
        int min = Math.max(1, words / Math.max(60, wpm));
        if (min < 60) return min + " min";
        return (min / 60) + " h " + (min % 60) + " min";
    }
}
