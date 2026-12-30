package dev.gridline.firetv;

import android.app.Activity;
import android.graphics.Color;
import android.media.tv.TvContract;
import android.media.tv.TvView;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import dev.gridline.shared.R;

/** Fire OS routes a generic passthrough VIEW intent to the tuner setup screen. */
public final class Ps5Activity extends Activity {
    static final String INPUT = "inputId";
    private TvView video;
    private TextView status;

    private final Runnable waiting = () -> showStatus("HDMI 1   /   Waiting for PS5 signal");

    private final TvView.TvInputCallback events =
            new TvView.TvInputCallback() {
                @Override
                public void onVideoAvailable(String id) {
                    status.removeCallbacks(waiting);
                    status.setVisibility(View.GONE);
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }

                @Override
                public void onVideoUnavailable(String id, int reason) {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    status.removeCallbacks(waiting);
                    status.postDelayed(waiting, 1500);
                }

                @Override
                public void onConnectionFailed(String id) {
                    showStatus("HDMI 1 unavailable   /   Press Back");
                }

                @Override
                public void onDisconnected(String id) {
                    showStatus("HDMI 1 disconnected   /   Press Back");
                }
            };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        video = new TvView(this);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1));
        status = new TextView(this);
        status.setTextSize(19);
        status.setTextColor(Color.WHITE);
        int size = Math.round(52 * getResources().getDisplayMetrics().density);
        status.setCompoundDrawablesWithIntrinsicBounds(
                null, getDrawable(R.drawable.ps5), null, null);
        status.setCompoundDrawablePadding(size / 3);
        root.addView(status, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        setContentView(root);
    }

    private void showStatus(String message) {
        status.removeCallbacks(waiting);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        showStatus("PS5   /   HDMI 1");
        status.postDelayed(waiting, 2500);
        String id = getIntent().getStringExtra(INPUT);
        video.setCallback(events);
        video.tune(id, TvContract.buildChannelUriForPassthroughInput(id));
        video.setStreamVolume(1f);
    }

    @Override
    protected void onStop() {
        status.removeCallbacks(waiting);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        video.setCallback(null);
        video.reset();
        super.onStop();
    }
}
