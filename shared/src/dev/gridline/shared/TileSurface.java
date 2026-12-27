package dev.gridline.shared;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/** Translucent circuitry behind the icon and label. Only focus and published opens change it. */
final class TileSurface extends View {
    private static final int CYAN = 0xff46fff2;
    private static final int PINK = 0xffff42ae;
    private static final int INK = 0xff081420;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path face = new Path();
    private final Path path = new Path();
    private TileStyle style = new TileStyle(0);
    private LinearGradient glass;
    private float unit, width, height;

    TileSurface(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    int level() {
        return style.level;
    }

    void setOpens(long count) {
        style = new TileStyle(count);
        glass = null;
        invalidate();
    }

    @Override
    public void setSelected(boolean selected) {
        if (selected == isSelected()) return;
        super.setSelected(selected);
        glass = null;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w == 0 || h == 0) return;
        // Keep all traces inside the clear space above the text, even on a narrow grid.
        unit = Math.min(getResources().getDisplayMetrics().density, Math.min(w / 160f, h / 95f));
        width = w / unit;
        height = h / unit;
        face.rewind();
        face.moveTo(1, 1);
        face.lineTo(width - 14, 1);
        face.lineTo(width - 1, 14);
        face.lineTo(width - 1, height - 1);
        face.lineTo(11, height - 1);
        face.lineTo(1, height - 11);
        face.close();
        glass = null;
    }

    private int tint(int base, int neon) {
        float b = style.brightness;
        return Color.argb(
                Color.alpha(base),
                Math.round(Color.red(base) * (1 - b) + Color.red(neon) * b),
                Math.round(Color.green(base) * (1 - b) + Color.green(neon) * b),
                Math.round(Color.blue(base) * (1 - b) + Color.blue(neon) * b));
    }

    private LinearGradient glass() {
        int[] colors =
                isSelected()
                        ? new int[] {
                            tint(0xfbedad0c, 0xffffc31f),
                            tint(0xfaf4de17, 0xfffff146),
                            tint(0xf7ffd61d, 0xfffff9ad)
                        }
                        : new int[] {
                            tint(0xca23172e, 0xff95225f),
                            tint(0xd508111e, 0xff092036),
                            tint(0xb9193443, 0xff00a29f)
                        };
        return new LinearGradient(0, height, width, 0, colors, null, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (glass == null) glass = glass();
        canvas.save();
        canvas.scale(unit, unit);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setShader(glass);
        canvas.drawPath(face, paint);
        paint.setShader(null);

        boolean focus = isSelected();
        float b = style.brightness;
        int trace = focus ? INK : CYAN;
        int accent = focus ? 0xff98064e : PINK;
        stroke(canvas, face, focus ? 0xfffffa9a : tint(0xff39515f, CYAN), 1, focus ? 1.8f : 1f);

        // Cut corner, thin return rail and three inset vents at the foot of the tile.
        path.rewind();
        path.moveTo(1, height - 31);
        path.lineTo(1, height - 11);
        path.lineTo(11, height - 1);
        path.lineTo(45, height - 1);
        stroke(canvas, path, accent, .55f + .45f * b, 2);
        path.rewind();
        path.moveTo(14, height - 6);
        path.lineTo(50, height - 6);
        path.lineTo(55, height - 1);
        stroke(canvas, path, accent, style.branch * .8f, 1);
        path.rewind();
        for (int i = 0; i < 3; i++) {
            float x = width - 12 - i * 5;
            path.moveTo(x, height - 11);
            path.lineTo(x - 4, height - 6);
        }
        stroke(canvas, path, trace, .4f + .6f * b, 2.5f);

        // New routes and their terminal pads fade in together from the upper right.
        canvas.translate(width, 0);
        path.rewind();
        path.moveTo(-52, 1);
        path.lineTo(-14, 1);
        path.lineTo(-1, 14);
        path.lineTo(-1, 36);
        stroke(canvas, path, trace, .66f + .34f * b, 2);
        path.rewind();
        path.moveTo(-1, 27);
        path.lineTo(-18, 10);
        path.lineTo(-54, 10);
        path.lineTo(-64, 20);
        path.lineTo(-80, 20);
        terminal(canvas, -82, 20, trace, .42f + .58f * b);

        path.rewind();
        path.moveTo(-1, 35);
        path.lineTo(-21, 15);
        path.lineTo(-51, 15);
        path.lineTo(-66, 30);
        terminal(canvas, -68, 32, trace, style.branch);

        path.rewind();
        path.moveTo(-1, 45);
        path.lineTo(-26, 20);
        path.lineTo(-46, 20);
        terminal(canvas, -49, 20, accent, style.junction);

        path.rewind();
        path.moveTo(-17, 29);
        path.lineTo(-33, 29);
        path.lineTo(-40, 36);
        path.lineTo(-51, 36);
        terminal(canvas, -54, 36, trace, style.lattice);
        canvas.restore();
    }

    private void terminal(Canvas canvas, float x, float y, int color, float opacity) {
        if (opacity <= 0) return;
        path.addCircle(x, y, 2.45f, Path.Direction.CW);
        if (!isSelected()) stroke(canvas, path, color, .16f * opacity * style.brightness, 4);
        stroke(canvas, path, color, opacity, 1.15f);
        if (style.junction > 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(isSelected() ? color : Color.WHITE);
            paint.setAlpha(Math.round(255 * opacity * style.junction));
            canvas.drawCircle(x, y, 1.35f, paint);
        }
    }

    private void stroke(Canvas canvas, Path shape, int color, float opacity, float thickness) {
        if (opacity <= 0) return;
        paint.setColor(color);
        paint.setAlpha(Math.round(255 * opacity));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(thickness);
        canvas.drawPath(shape, paint);
    }
}
