package com.chatlivro;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.View;

import java.io.File;

/** Custom views: avatar, typing dots and the thin progress line. */
final class Views {
    private Views() {}

    static final class Avatar extends View {
        private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(40);
        private Bitmap bmp;
        private String initials = "?";
        private int[] colors = Ui.AVATAR[0];
        private final boolean rect;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix m = new Matrix();
        private final RectF rf = new RectF();

        Avatar(Context c, boolean rect) {
            super(c);
            this.rect = rect;
            tp.setColor(0xFFFFFFFF);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        }

        void set(Book b) {
            bmp = null;
            if (b.hasCover) {
                String k = new File(Library.dir(getContext(), b.id), "cover.jpg").getPath();
                bmp = CACHE.get(k);
                if (bmp == null) {
                    bmp = BitmapFactory.decodeFile(k);
                    if (bmp != null) CACHE.put(k, bmp);
                }
            }
            initials = Ui.initials(b.title);
            colors = Ui.avatarColors(b.title);
            invalidate();
        }

        boolean hasImage() {
            return bmp != null;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
            rf.set(0, 0, w, h);
            if (bmp != null) {
                BitmapShader sh = new BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                float sc = Math.max(w / bmp.getWidth(), h / bmp.getHeight());
                m.setScale(sc, sc);
                m.postTranslate((w - bmp.getWidth() * sc) / 2f, (h - bmp.getHeight() * sc) / 2f);
                sh.setLocalMatrix(m);
                p.setShader(sh);
            } else {
                p.setShader(new LinearGradient(0, 0, w, h, colors[0], colors[1], Shader.TileMode.CLAMP));
            }
            if (rect) c.drawRoundRect(rf, Ui.dp(14), Ui.dp(14), p);
            else c.drawCircle(w / 2f, h / 2f, r, p);
            if (bmp == null) {
                tp.setTextSize(r * 0.78f);
                float y = h / 2f - (tp.descent() + tp.ascent()) / 2f;
                c.drawText(initials, w / 2f, y, tp);
            }
        }
    }

    static final class Typing extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Typing(Context c) {
            super(c);
            p.setColor(Ui.SUB);
        }

        @Override
        protected void onDraw(Canvas c) {
            long t = SystemClock.uptimeMillis();
            float cx = getWidth() / 2f, cy = getHeight() / 2f, gap = Ui.dp(9), r = Ui.dp(3.6f);
            for (int i = 0; i < 3; i++) {
                double ph = t / 1000.0 * Math.PI * 2 * 1.1 - i * 0.9;
                float a = (float) (Math.sin(ph) + 1) / 2f;
                p.setAlpha((int) (70 + 185 * a));
                c.drawCircle(cx + (i - 1) * gap, cy - a * Ui.dp(3), r, p);
            }
            if (isShown()) postInvalidateOnAnimation();
        }
    }

    static final class ProgressLine extends View {
        private float frac;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        ProgressLine(Context c) {
            super(c);
        }

        void set(float f) {
            frac = Math.max(0, Math.min(1, f));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawColor(Ui.DIVIDER);
            p.setColor(Ui.ACCENT);
            c.drawRect(0, 0, getWidth() * frac, getHeight(), p);
        }
    }
}
