package com.chatlivro;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Small vector icons drawn on a 24x24 grid. */
final class Icon extends Drawable {
    static final int BACK = 0, SEND = 1, PLAY = 2, PAUSE = 3, VOLUME = 4, MUTE = 5, LIST = 6, MORE = 7,
            PLUS = 8, SEARCH = 9, BOOK = 10, CLOSE = 11, DOWN = 12, MOON = 13, SUN = 14, STAR = 15;

    private int type;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rf = new RectF();

    Icon(int type, int color) {
        this.type = type;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(2f);
        fill.setStyle(Paint.Style.FILL);
        fill.setStrokeJoin(Paint.Join.ROUND);
        setColor(color);
    }

    void setColor(int c) {
        stroke.setColor(c);
        fill.setColor(c);
        invalidateSelf();
    }

    void setType(int t) {
        type = t;
        invalidateSelf();
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2) {
        c.drawLine(x1, y1, x2, y2, stroke);
    }

    private void poly(Canvas c, float... p) {
        path.reset();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        c.drawPath(path, stroke);
    }

    private void speaker(Canvas c) {
        path.reset();
        path.moveTo(3.5f, 9.5f);
        path.lineTo(7f, 9.5f);
        path.lineTo(11.5f, 5.5f);
        path.lineTo(11.5f, 18.5f);
        path.lineTo(7f, 14.5f);
        path.lineTo(3.5f, 14.5f);
        path.close();
        c.drawPath(path, fill);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height()) / 24f;
        c.save();
        c.translate(b.left + (b.width() - 24 * s) / 2f, b.top + (b.height() - 24 * s) / 2f);
        c.scale(s, s);
        path.reset();
        switch (type) {
            case BACK:
                line(c, 19, 12, 5, 12);
                poly(c, 11, 6, 5, 12, 11, 18);
                break;
            case SEND:
                path.moveTo(3.5f, 19.5f);
                path.lineTo(21f, 12f);
                path.lineTo(3.5f, 4.5f);
                path.lineTo(3.5f, 10.3f);
                path.lineTo(14f, 12f);
                path.lineTo(3.5f, 13.7f);
                path.close();
                c.drawPath(path, fill);
                break;
            case PLAY:
                path.moveTo(8, 5.5f);
                path.lineTo(18.5f, 12);
                path.lineTo(8, 18.5f);
                path.close();
                c.drawPath(path, fill);
                stroke.setStrokeWidth(1.5f);
                c.drawPath(path, stroke);
                stroke.setStrokeWidth(2f);
                break;
            case PAUSE:
                rf.set(6.5f, 5.5f, 10.3f, 18.5f);
                c.drawRoundRect(rf, 1.4f, 1.4f, fill);
                rf.set(13.7f, 5.5f, 17.5f, 18.5f);
                c.drawRoundRect(rf, 1.4f, 1.4f, fill);
                break;
            case VOLUME:
                speaker(c);
                rf.set(8f, 8.5f, 15f, 15.5f);
                c.drawArc(rf, -55, 110, false, stroke);
                rf.set(5f, 4.5f, 20f, 19.5f);
                c.drawArc(rf, -55, 110, false, stroke);
                break;
            case MUTE:
                speaker(c);
                line(c, 15.5f, 9.5f, 20.5f, 14.5f);
                line(c, 20.5f, 9.5f, 15.5f, 14.5f);
                break;
            case LIST:
                line(c, 9, 7, 20, 7);
                line(c, 9, 12, 20, 12);
                line(c, 9, 17, 20, 17);
                c.drawCircle(4.8f, 7, 1.4f, fill);
                c.drawCircle(4.8f, 12, 1.4f, fill);
                c.drawCircle(4.8f, 17, 1.4f, fill);
                break;
            case MORE:
                c.drawCircle(12, 5.5f, 1.9f, fill);
                c.drawCircle(12, 12, 1.9f, fill);
                c.drawCircle(12, 18.5f, 1.9f, fill);
                break;
            case PLUS:
                stroke.setStrokeWidth(2.4f);
                line(c, 12, 5, 12, 19);
                line(c, 5, 12, 19, 12);
                stroke.setStrokeWidth(2f);
                break;
            case SEARCH:
                c.drawCircle(10.5f, 10.5f, 6f, stroke);
                line(c, 15f, 15f, 20f, 20f);
                break;
            case BOOK:
                path.moveTo(12, 7);
                path.cubicTo(10, 5.5f, 6.5f, 5, 3.5f, 5.5f);
                path.lineTo(3.5f, 18);
                path.cubicTo(6.5f, 17.5f, 10, 18, 12, 19.5f);
                path.cubicTo(14, 18, 17.5f, 17.5f, 20.5f, 18);
                path.lineTo(20.5f, 5.5f);
                path.cubicTo(17.5f, 5, 14, 5.5f, 12, 7);
                path.lineTo(12, 19.5f);
                c.drawPath(path, stroke);
                break;
            case CLOSE:
                line(c, 6, 6, 18, 18);
                line(c, 18, 6, 6, 18);
                break;
            case DOWN:
                poly(c, 6, 9, 12, 15, 18, 9);
                break;
            case MOON:
                Path a = new Path();
                a.addCircle(12, 12, 8, Path.Direction.CW);
                Path m = new Path();
                m.addCircle(16.5f, 8f, 6.5f, Path.Direction.CW);
                a.op(m, Path.Op.DIFFERENCE);
                c.drawPath(a, fill);
                break;
            case SUN:
                c.drawCircle(12, 12, 4, fill);
                for (int i = 0; i < 8; i++) {
                    double ang = Math.PI / 4 * i;
                    line(c, 12 + (float) Math.cos(ang) * 7, 12 + (float) Math.sin(ang) * 7,
                            12 + (float) Math.cos(ang) * 9.5f, 12 + (float) Math.sin(ang) * 9.5f);
                }
                break;
            case STAR:
                path.reset();
                for (int i = 0; i < 10; i++) {
                    double ang = -Math.PI / 2 + Math.PI / 5 * i;
                    float r = i % 2 == 0 ? 9.5f : 4f;
                    float x = 12 + (float) Math.cos(ang) * r, y = 12.6f + (float) Math.sin(ang) * r;
                    if (i == 0) path.moveTo(x, y);
                    else path.lineTo(x, y);
                }
                path.close();
                c.drawPath(path, fill);
                break;
        }
        c.restore();
    }

    @Override
    public void setAlpha(int a) {
        stroke.setAlpha(a);
        fill.setAlpha(a);
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        stroke.setColorFilter(cf);
        fill.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
