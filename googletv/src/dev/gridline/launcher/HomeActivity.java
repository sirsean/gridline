package dev.gridline.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import dev.gridline.shared.BaseHomeActivity;
import dev.gridline.shared.R;

/** Keep the installed Google TV component stable across updates. */
public final class HomeActivity extends BaseHomeActivity {
    @Override
    protected View createBackdrop() {
        return new Backdrop();
    }

    private final class Backdrop extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Bitmap wallpaper =
                BitmapFactory.decodeResource(getResources(), R.drawable.trace_bus_lines);
        private final RectF wallpaperBounds = new RectF();

        Backdrop() {
            super(HomeActivity.this);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float scale =
                    Math.max((float) w / wallpaper.getWidth(), (float) h / wallpaper.getHeight());
            float width = wallpaper.getWidth() * scale, height = wallpaper.getHeight() * scale;
            wallpaperBounds.set(
                    (w - width) / 2, (h - height) / 2, (w + width) / 2, (h + height) / 2);
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawBitmap(wallpaper, null, wallpaperBounds, paint);
            paint.setStrokeWidth(dp(.5f));
            paint.setColor(Color.rgb(63, 60, 24));
            c.drawLine(dp(48), dp(130), getWidth() - dp(48), dp(130), paint);
            paint.setColor(YELLOW);
            c.drawRect(dp(48), dp(130), dp(100), dp(131), paint);
        }
    }
}
