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
    private static final int GOLD = 0xffba7910;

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

    private static int tint(int base, int neon, float b) {
        return Color.argb(
                Color.alpha(base),
                Math.round(Color.red(base) * (1 - b) + Color.red(neon) * b),
                Math.round(Color.green(base) * (1 - b) + Color.green(neon) * b),
                Math.round(Color.blue(base) * (1 - b) + Color.blue(neon) * b));
    }

    private LinearGradient glass() {
        // Give usage a large area of color that reads from across the room. Keep the
        // label end dark and mute the wallpaper beneath even the quietest tiles.
        int[] colors;
        if (isSelected()) {
            colors = new int[] {0xfbf0bb15, 0xfbf4de17, 0xfbffe657};
        } else if (style.level == 0) {
            colors = new int[] {0xed101117, 0xed11141a, 0xed191d23};
        } else {
            colors =
                    new int[] {
                        tint(0xed101421, 0xff682144, style.accent),
                        tint(0xed0d1523, 0xff093c50, style.brightness),
                        tint(0xe618293e, 0xff009895, style.brightness)
                    };
        }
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
        int rim = focus ? 0xfffff39a : tint(0xff30353e, 0xff309993, style.brightness);
        stroke(canvas, face, rim, 1, focus ? 1.8f : 1f);
        if (style.level > 0) drawCircuit(canvas, focus);
        canvas.restore();
    }

    private void drawCircuit(Canvas canvas, boolean focus) {
        int trace = focus ? INK : CYAN;
        if (style.accent > 0) {
            path.rewind();
            path.moveTo(1, height - 26);
            path.lineTo(1, height - 11);
            path.lineTo(11, height - 1);
            path.lineTo(42, height - 1);
            stroke(canvas, path, focus ? GOLD : PINK, style.accent, 2);
        }

        // The first visit lights only the bevel. Grow it along the rim with use.
        canvas.translate(width, 0);
        float reach = 6 + 24 * style.brightness;
        path.rewind();
        path.moveTo(-14 - reach, 1);
        path.lineTo(-14, 1);
        path.lineTo(-1, 14);
        path.lineTo(-1, 14 + reach);
        stroke(canvas, path, focus ? GOLD : CYAN, style.corner, 2);

        if (style.trace > 0) {
            path.rewind();
            path.moveTo(-1, 36);
            path.lineTo(-22, 15);
            path.lineTo(-49, 15);
            path.lineTo(-61, 27);
            path.lineTo(-74, 27);
            path.addCircle(-77, 27, 3, Path.Direction.CW);
            stroke(canvas, path, trace, style.trace * .85f, 1.4f);
        }
        if (style.branch > 0) {
            path.rewind();
            path.moveTo(-1, 50);
            path.lineTo(-26, 25);
            path.lineTo(-44, 25);
            path.lineTo(-56, 37);
            path.addCircle(-58, 39, 3, Path.Direction.CW);
            stroke(canvas, path, trace, style.branch * .85f, 1.4f);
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
