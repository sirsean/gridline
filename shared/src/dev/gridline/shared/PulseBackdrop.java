package dev.gridline.shared;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Animate only the wallpaper. No work on the app catalog, tile grid or focus path. */
final class PulseBackdrop extends View implements Runnable {
    private static final ColorMatrixColorFilter[] FILTERS =
            new ColorMatrixColorFilter[WallpaperPulse.FRAMES];

    static {
        for (int i = 0; i < FILTERS.length; i++) {
            FILTERS[i] = new ColorMatrixColorFilter(WallpaperPulse.colorMatrix(i));
        }
    }

    private final WallpaperPulse pulse = new WallpaperPulse();
    private final Bitmap wallpaper;
    private final RectF bounds = new RectF();
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint divider = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean active, visible, screenOn = true;

    PulseBackdrop(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        wallpaper = BitmapFactory.decodeResource(getResources(), R.drawable.trace_bus_lines);
    }

    void setActive(boolean active) {
        this.active = active;
        updatePlayback();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visible = isVisible;
        updatePlayback();
    }

    @Override
    public void onScreenStateChanged(int screenState) {
        super.onScreenStateChanged(screenState);
        screenOn = screenState == SCREEN_STATE_ON;
        updatePlayback();
    }

    @Override
    protected void onDetachedFromWindow() {
        visible = false;
        updatePlayback();
        super.onDetachedFromWindow();
    }

    private void updatePlayback() {
        boolean play = active && visible && screenOn && isAttachedToWindow();
        boolean enabled = play && ValueAnimator.areAnimatorsEnabled();
        if (pulse.setRunning(enabled, SystemClock.uptimeMillis())) {
            if (enabled) run();
            else removeCallbacks(this);
        }
        if (play && !enabled && image.getColorFilter() != null) {
            image.setColorFilter(null);
            invalidate();
        }
    }

    @Override
    public void run() {
        if (!pulse.running()) return;
        image.setColorFilter(FILTERS[pulse.frame(SystemClock.uptimeMillis())]);
        invalidate();
        postOnAnimationDelayed(this, WallpaperPulse.FRAME_MS);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float scale = Math.max((float) w / wallpaper.getWidth(), (float) h / wallpaper.getHeight());
        float width = wallpaper.getWidth() * scale, height = wallpaper.getHeight() * scale;
        bounds.set((w - width) / 2, (h - height) / 2, (w + width) / 2, (h + height) / 2);
    }

    private int dp(float n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawBitmap(wallpaper, null, bounds, image);
        divider.setStrokeWidth(dp(.5f));
        divider.setColor(Color.rgb(63, 60, 24));
        c.drawLine(dp(48), dp(130), getWidth() - dp(48), dp(130), divider);
        divider.setColor(Color.rgb(244, 222, 23));
        c.drawRect(dp(48), dp(130), dp(100), dp(131), divider);
    }
}
