package dev.gridline.shared;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Offline home screen. A visible Home snapshot is never rebound or reordered. */
public abstract class BaseHomeActivity extends Activity {
    private static final String TAG = "SirseanHome";
    private static final int BG = Color.rgb(8, 10, 11),
            PANEL = Color.rgb(17, 20, 21),
            LINE = Color.rgb(41, 45, 43);
    private static final int YELLOW = Color.rgb(244, 222, 23),
            WHITE = Color.rgb(236, 239, 230),
            MUTED = Color.rgb(145, 153, 145);
    private static final String[] PAGES = {"HOME", "ALL APPS", "INPUTS"};
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final Map<String, String> displayNames = new LinkedHashMap<>();
    private final Map<String, Tile> homeTiles = new LinkedHashMap<>();
    private final List<TextView> tabs = new ArrayList<>();
    private final List<View> pageTiles = new ArrayList<>();
    private List<String> pins, hidden;
    private SharedPreferences prefs;
    private Typeface font;
    private PopularityStore store;
    private PopularitySession popularity;
    private PopularitySession.Snapshot renderedSnapshot;
    private List<PopularityLayout.Placement> homeNavigation = Collections.emptyList();
    private Catalog catalog, pendingCatalog;
    private FrameLayout root, homeGrid;
    private LinearLayout body;
    private ScrollView scroll;
    private TextView clock, date, settings;
    private boolean ready, started, resumed, refreshing, catalogDirty = true;
    private int page, loadGeneration, homeBindings;
    private long savedRevision = -1;
    private TvInputManager inputManager;
    private boolean inputCallbackRegistered, packageReceiverRegistered;
    private final ViewTreeObserver.OnPreDrawListener firstFrameGate = () -> ready;

    private static final class Entry {
        final String id, name;
        final Intent intent;
        final Drawable icon;

        Entry(String id, String name, Intent intent, Drawable icon) {
            this.id = id;
            this.name = name;
            this.intent = intent;
            this.icon = icon;
        }
    }

    private static final class Catalog {
        final List<Entry> apps, inputs;
        final Map<String, Entry> byId = new LinkedHashMap<>();

        Catalog(List<Entry> apps, List<Entry> inputs) {
            this.apps = apps;
            this.inputs = inputs;
            for (Entry e : apps) byId.put(e.id, e);
            for (Entry e : inputs) byId.put(e.id, e);
        }
    }

    private final Runnable clockTick =
            new Runnable() {
                @Override
                public void run() {
                    if (!resumed) return;
                    Date now = new Date();
                    clock.setText(DateFormat.getTimeInstance(DateFormat.SHORT).format(now));
                    date.setText(
                            new SimpleDateFormat("EEE, MMM d", Locale.getDefault())
                                    .format(now)
                                    .toUpperCase(Locale.getDefault()));
                    handler.postDelayed(this, 60000 - System.currentTimeMillis() % 60000);
                }
            };
    private final BroadcastReceiver packages =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    markCatalogDirty();
                }
            };
    private final TvInputManager.TvInputCallback inputChanges =
            new TvInputManager.TvInputCallback() {
                @Override
                public void onInputAdded(String id) {
                    markCatalogDirty();
                }

                @Override
                public void onInputRemoved(String id) {
                    markCatalogDirty();
                }

                @Override
                public void onInputUpdated(String id) {
                    markCatalogDirty();
                }

                @Override
                public void onInputStateChanged(String id, int state) {
                    markCatalogDirty();
                }
            };

    protected boolean excludeApp(String packageName) {
        return getPackageName().equals(packageName);
    }

    protected void migrateFavorites(
            SharedPreferences prefs, List<String> pins, List<String> hidden) {}

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("gridline", MODE_PRIVATE);
        font = getResources().getFont(R.font.share_tech_mono);
        store = PopularityStore.get(this);
        String[] ids = getResources().getStringArray(R.array.default_pins),
                names = getResources().getStringArray(R.array.default_pin_labels);
        for (int i = 0; i < ids.length && i < names.length; i++) displayNames.put(ids[i], names[i]);
        pins = readList("pins");
        hidden = readList("hidden");
        int revision = getResources().getInteger(R.integer.default_home_revision);
        if (!prefs.contains("pins") || prefs.getInt("home_revision", 0) < revision) {
            pins.clear();
            for (String id : ids) {
                pins.add(id);
                hidden.remove(id);
            }
            saveLists();
            prefs.edit().putInt("home_revision", revision).apply();
        }
        migrateFavorites(prefs, pins, hidden);
        getWindow()
                .setFlags(
                        WindowManager.LayoutParams.FLAG_FULLSCREEN,
                        WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setWindowAnimations(0);
        getWindow()
                .getDecorView()
                .setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        // Avoid returning through a cached image of the previous tile positions.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        buildChrome();
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        filter.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33)
            registerReceiver(packages, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(packages, filter);
        packageReceiverRegistered = true;
        inputManager = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (inputManager != null)
            try {
                inputManager.registerCallback(inputChanges, handler);
                inputCallbackRegistered = true;
            } catch (RuntimeException ignored) {
            }
        requestCatalogRefresh();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // The view has not appeared yet; onStop has normally prepared this already.
        if (ready) commitHiddenHome();
        started = true;
        if (popularity != null) popularity.setVisible(true);
        Log.d(TAG, "start: snapshot locked");
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        handler.removeCallbacks(clockTick);
        handler.post(clockTick);
        overridePendingTransition(0, 0);
        // No package scan, grid rebuild, ranking, or focus reset here. A paused
        // activity can still be visible beneath a dialog or a settings panel.
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(clockTick);
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        if (popularity != null) popularity.setVisible(false);
        if (ready) commitHiddenHome();
        requestCatalogRefresh();
        Log.d(TAG, "stop: Home fully hidden");
    }

    @Override
    protected void onDestroy() {
        loadGeneration++;
        handler.removeCallbacksAndMessages(null);
        if (packageReceiverRegistered) unregisterReceiver(packages);
        if (inputCallbackRegistered) inputManager.unregisterCallback(inputChanges);
        loader.shutdown();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (ready && intent.hasCategory(Intent.CATEGORY_HOME)) showPage(0, true);
        // Repeated Home presses reuse the published snapshot, even with pending counts.
    }

    private int dp(float n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, float size, int color, boolean spaced) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(font);
        v.setFontFeatureSettings("tnum");
        if (spaced) v.setLetterSpacing(.07f);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setIncludeFontPadding(false);
        return v;
    }

    private LinearLayout column() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private LinearLayout row() {
        LinearLayout v = new LinearLayout(this);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private String displayName(String id, CharSequence label) {
        if (displayNames.containsKey(id)) return displayNames.get(id);
        return label == null || label.toString().trim().isEmpty() ? id : label.toString().trim();
    }

    private void buildChrome() {
        root = new FrameLayout(this);
        root.addView(new Backdrop(), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout layout = column();
        layout.setPadding(dp(48), dp(28), dp(48), dp(18));
        root.addView(layout, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        root.getViewTreeObserver().addOnPreDrawListener(firstFrameGate);
        LinearLayout header = row();
        header.addView(new Wordmark(), new LinearLayout.LayoutParams(dp(154), dp(36)));
        header.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout time = column();
        time.setGravity(Gravity.RIGHT);
        clock = text("", 23, WHITE, true);
        date = text("", 8, MUTED, true);
        time.addView(clock);
        time.addView(date);
        header.addView(time);
        layout.addView(header, new LinearLayout.LayoutParams(-1, dp(44)));
        LinearLayout navigation = row();
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, dp(44));
        np.topMargin = dp(16);
        layout.addView(navigation, np);
        for (int i = 0; i < PAGES.length; i++) {
            final int target = i;
            TextView tab = text(PAGES[i], 10, MUTED, true);
            tab.setId(View.generateViewId());
            tab.setGravity(Gravity.CENTER);
            tab.setFocusable(true);
            tab.setClickable(true);
            tab.setOnClickListener(
                    v -> {
                        if (ready) showPage(target, true);
                    });
            tab.setOnFocusChangeListener((v, f) -> styleTabs());
            if (i == 0)
                tab.setOnLongClickListener(
                        v -> {
                            showLauncherOptions();
                            return true;
                        });
            navigation.addView(tab, new LinearLayout.LayoutParams(dp(100), dp(32)));
            tabs.add(tab);
        }
        navigation.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        settings = text("SETTINGS  /", 10, MUTED, true);
        settings.setGravity(Gravity.CENTER);
        settings.setFocusable(true);
        settings.setClickable(true);
        settings.setOnClickListener(v -> launchControl(new Intent(Settings.ACTION_SETTINGS)));
        settings.setOnLongClickListener(
                v -> {
                    showLauncherOptions();
                    return true;
                });
        settings.setOnFocusChangeListener(
                (v, f) -> {
                    settings.setBackgroundColor(f ? YELLOW : Color.TRANSPARENT);
                    settings.setTextColor(f ? BG : MUTED);
                });
        navigation.addView(settings, new LinearLayout.LayoutParams(dp(110), dp(32)));
        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        body = column();
        body.setPadding(dp(3), dp(3), dp(3), dp(12));
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1);
        sp.topMargin = dp(18);
        layout.addView(scroll, sp);
        layout.addView(
                text("HOLD OK  /  OPTIONS", 8, MUTED, true),
                new LinearLayout.LayoutParams(-1, dp(22)));
    }

    private void styleTabs() {
        for (int i = 0; i < tabs.size(); i++) {
            TextView t = tabs.get(i);
            t.setTextColor(t.hasFocus() ? BG : i == page ? YELLOW : MUTED);
            t.setBackgroundColor(t.hasFocus() ? YELLOW : Color.TRANSPARENT);
        }
    }

    private void markCatalogDirty() {
        catalogDirty = true;
        requestCatalogRefresh();
    }

    private void requestCatalogRefresh() {
        if (isDestroyed() || refreshing || !catalogDirty || (ready && started)) return;
        refreshing = true;
        catalogDirty = false;
        final int generation = ++loadGeneration;
        loader.execute(
                () -> {
                    PopularitySession.State state = store.load();
                    Catalog result = readCatalog();
                    handler.post(
                            () -> {
                                if (isDestroyed() || generation != loadGeneration) return;
                                refreshing = false;
                                pendingCatalog = result;
                                if (!ready) {
                                    popularity = new PopularitySession(state);
                                    commitHiddenHome();
                                    ready = true;
                                    popularity.setVisible(started);
                                    root.getViewTreeObserver()
                                            .removeOnPreDrawListener(firstFrameGate);
                                    root.requestLayout();
                                    root.invalidate();
                                } else if (!started) commitHiddenHome();
                                // A late result is staged, never rebound beneath the user's focus.
                                requestCatalogRefresh();
                            });
                });
    }

    private Catalog readCatalog() {
        PackageManager pm = getPackageManager();
        Map<String, ResolveInfo> resolved = new LinkedHashMap<>();
        for (String category :
                new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo r :
                    pm.queryIntentActivities(
                            new Intent(Intent.ACTION_MAIN).addCategory(category), 0))
                if (!excludeApp(r.activityInfo.packageName))
                    resolved.putIfAbsent(r.activityInfo.packageName, r);
        }
        List<Entry> result = new ArrayList<>();
        for (ResolveInfo r : resolved.values()) {
            ActivityInfo a = r.activityInfo;
            Intent open =
                    new Intent(Intent.ACTION_MAIN)
                            .setComponent(new ComponentName(a.packageName, a.name))
                            .addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK
                                            | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try {
                result.add(
                        new Entry(
                                a.packageName,
                                displayName(a.packageName, r.loadLabel(pm)),
                                open,
                                r.loadIcon(pm)));
            } catch (RuntimeException ignored) {
            }
        }
        Collections.sort(
                result, Comparator.comparing(e -> e.name.toLowerCase(Locale.getDefault())));
        return new Catalog(result, inputEntries());
    }

    private List<Entry> inputEntries() {
        List<Entry> result = new ArrayList<>();
        TvInputManager manager = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (manager != null)
            try {
                List<TvInputInfo> list = manager.getTvInputList();
                for (TvInputInfo input : list) {
                    if (!input.isPassthroughInput() || input.isHidden(this)) continue;
                    boolean child = false;
                    for (TvInputInfo other : list)
                        if (input.getId().equals(other.getParentId()) && !other.isHidden(this))
                            child = true;
                    if (child) continue;
                    CharSequence label = input.loadCustomLabel(this);
                    if (label == null) label = input.loadLabel(this);
                    String id = "input:" + input.getId();
                    result.add(
                            new Entry(
                                    id,
                                    displayName(id, label),
                                    new Intent(
                                            Intent.ACTION_VIEW,
                                            TvContract.buildChannelUriForPassthroughInput(
                                                    input.getId())),
                                    input.loadIcon(this)));
                }
            } catch (RuntimeException ignored) {
            }
        result.add(
                new Entry(
                        "input-settings",
                        "Input settings",
                        new Intent(TvInputManager.ACTION_SETUP_INPUTS),
                        null));
        return result;
    }

    private List<String> favorites() {
        List<String> ids = new ArrayList<>();
        for (String id : pins) if (catalog.byId.containsKey(id)) ids.add(id);
        if (ids.isEmpty()) for (Entry e : catalog.apps) if (!hidden.contains(e.id)) ids.add(e.id);
        return ids;
    }

    private void savePopularity() {
        if (popularity.revision() != savedRevision) {
            store.save(popularity.state());
            savedRevision = popularity.revision();
        }
    }

    private void commitHiddenHome() {
        if (ready && started) throw new IllegalStateException("Attempt to replace visible Home");
        boolean metadataChanged = pendingCatalog != null;
        if (metadataChanged) {
            catalog = pendingCatalog;
            pendingCatalog = null;
        }
        PopularitySession.Snapshot snapshot = popularity.publish(favorites());
        if (snapshot != renderedSnapshot || metadataChanged || homeGrid == null)
            bindHiddenHome(snapshot);
        savePopularity();
        showPage(0, true);
    }

    private void bindHiddenHome(PopularitySession.Snapshot snapshot) {
        if (ready && started) throw new IllegalStateException("Attempt to bind visible Home");
        homeBindings++;
        if (homeGrid == null) homeGrid = new FrameLayout(this);
        List<String> keep = new ArrayList<>(snapshot.favorites);
        keep.add(PopularityLayout.ALL_APPS);
        for (String id : new ArrayList<>(homeTiles.keySet()))
            if (!keep.contains(id)) {
                homeGrid.removeView(homeTiles.remove(id));
            }
        int width = (getResources().getConfiguration().screenWidthDp - 96 - 6 - 4 * 12) / 5,
                rows = 3;
        for (PopularityLayout.Placement p : snapshot.placements) {
            Entry entry = catalog.byId.get(p.id);
            Tile tile = homeTiles.get(p.id);
            if (tile == null) {
                tile = new Tile(entry, true);
                homeTiles.put(p.id, tile);
                homeGrid.addView(tile);
            }
            tile.bind(entry, p.count);
            place(tile, p.row, p.col, width);
            rows = Math.max(rows, p.row + 1);
        }
        Entry utility =
                new Entry(
                        PopularityLayout.ALL_APPS, "All Apps", null, getDrawable(R.drawable.apps));
        Tile all = homeTiles.get(utility.id);
        if (all == null) {
            all = new Tile(utility, true);
            homeTiles.put(utility.id, all);
            homeGrid.addView(all);
        }
        all.bind(utility, 0);
        place(
                all,
                snapshot.placements.isEmpty() ? 1 : 2,
                snapshot.placements.isEmpty() ? 2 : 3,
                width);
        List<PopularityLayout.Placement> navigation = new ArrayList<>(snapshot.placements);
        navigation.add(
                new PopularityLayout.Placement(
                        PopularityLayout.ALL_APPS,
                        snapshot.placements.isEmpty() ? 1 : 2,
                        snapshot.placements.isEmpty() ? 2 : 3,
                        0));
        homeNavigation = Collections.unmodifiableList(navigation);
        homeGrid.setLayoutParams(
                new LinearLayout.LayoutParams(-1, dp(rows * 95 + (rows - 1) * 12)));
        renderedSnapshot = snapshot;
        Log.i(
                TAG,
                "publish: hidden="
                        + !started
                        + " initial="
                        + !ready
                        + " revision="
                        + popularity.revision()
                        + " center="
                        + snapshot.centerId());
    }

    private void place(View tile, int row, int col, int width) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(width), dp(95));
        p.leftMargin = dp(col * (width + 12));
        p.topMargin = dp(row * (95 + 12));
        tile.setLayoutParams(p);
    }

    private void showPage(int target, boolean focus) {
        if (renderedSnapshot == null) return;
        boolean changed = page != target || body.getChildCount() == 0;
        page = target;
        styleTabs();
        if (page == 0) {
            if (body.getChildCount() != 1 || body.getChildAt(0) != homeGrid) {
                body.removeAllViews();
                body.addView(homeGrid);
            }
            if (focus) focusCenter();
        } else {
            if (changed || body.getChildCount() == 0) buildLibrary();
            if (focus && !pageTiles.isEmpty()) pageTiles.get(0).requestFocus();
        }
        if (changed) scroll.scrollTo(0, 0);
    }

    private void focusCenter() {
        Tile center = homeTiles.get(renderedSnapshot.centerId());
        if (center != null) {
            scroll.scrollTo(0, 0);
            center.requestFocus();
        }
    }

    private void buildLibrary() {
        body.removeAllViews();
        pageTiles.clear();
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(5);
        body.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        int width = (getResources().getConfiguration().screenWidthDp - 96 - 6 - 4 * 12) / 5;
        List<Entry> entries = new ArrayList<>();
        for (Entry e : page == 1 ? catalog.apps : catalog.inputs)
            if (page == 2 || !hidden.contains(e.id)) entries.add(e);
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            Tile tile = new Tile(entry, false);
            tile.bind(entry, renderedSnapshot.count(entry.id));
            GridLayout.LayoutParams p =
                    new GridLayout.LayoutParams(GridLayout.spec(i / 5), GridLayout.spec(i % 5));
            p.width = dp(width);
            p.height = dp(112);
            p.rightMargin = i % 5 == 4 ? 0 : dp(12);
            p.bottomMargin = dp(14);
            grid.addView(tile, p);
            pageTiles.add(tile);
        }
        if (page == 1) {
            TextView manage = text("MANAGE HIDDEN APPS  /", 10, MUTED, true);
            manage.setPadding(dp(8), dp(8), dp(8), dp(8));
            manage.setFocusable(true);
            manage.setClickable(true);
            manage.setOnFocusChangeListener(
                    (v, f) -> {
                        manage.setTextColor(f ? BG : MUTED);
                        manage.setBackgroundColor(f ? YELLOW : Color.TRANSPARENT);
                    });
            manage.setOnClickListener(v -> manageHidden());
            body.addView(manage);
        }
        for (int i = 0; i < pageTiles.size(); i++) {
            View tile = pageTiles.get(i);
            if (i < 5) tile.setNextFocusUpId(tabs.get(page).getId());
            if (i % 5 > 0) tile.setNextFocusLeftId(pageTiles.get(i - 1).getId());
            if (i % 5 < 4 && i + 1 < pageTiles.size())
                tile.setNextFocusRightId(pageTiles.get(i + 1).getId());
            if (i >= 5) tile.setNextFocusUpId(pageTiles.get(i - 5).getId());
            if (i + 5 < pageTiles.size()) tile.setNextFocusDownId(pageTiles.get(i + 5).getId());
        }
    }

    private final class Tile extends FrameLayout {
        private Entry entry;
        private final TextView number, label;
        private final ImageView icon;
        private final TileSurface surface;

        Tile(Entry entry, boolean compact) {
            super(BaseHomeActivity.this);
            this.entry = entry;
            setId(View.generateViewId());
            setTag(entry.id);
            setFocusable(true);
            setClickable(true);
            surface = new TileSurface();
            addView(surface, new FrameLayout.LayoutParams(-1, -1));
            number = text("0", 8, MUTED, true);
            number.setTag("open-count");
            FrameLayout.LayoutParams np =
                    new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
            np.setMargins(0, dp(12), dp(14), 0);
            addView(number, np);
            icon = new ImageView(BaseHomeActivity.this);
            FrameLayout.LayoutParams ip =
                    new FrameLayout.LayoutParams(dp(compact ? 28 : 36), dp(compact ? 28 : 36));
            ip.setMargins(dp(16), dp(compact ? 14 : 18), 0, 0);
            addView(icon, ip);
            label = text("", 17, WHITE, false);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, dp(28), Gravity.BOTTOM);
            lp.setMargins(dp(16), 0, dp(12), dp(compact ? 12 : 15));
            addView(label, lp);
            setOnFocusChangeListener(
                    (v, f) -> {
                        surface.focused = f;
                        surface.invalidate();
                        label.setTextColor(f ? BG : WHITE);
                        number.setTextColor(f ? BG : MUTED);
                    });
            setOnClickListener(
                    v -> {
                        if (this.entry.id.equals(PopularityLayout.ALL_APPS)) showPage(1, true);
                        else launchEntry(this.entry);
                    });
            setOnLongClickListener(
                    v -> {
                        if (this.entry.id.equals(PopularityLayout.ALL_APPS)) showLauncherOptions();
                        else if (!this.entry.id.equals("input-settings")) appOptions(this.entry);
                        return true;
                    });
        }

        void bind(Entry entry, long count) {
            boolean changed = this.entry != entry;
            this.entry = entry;
            boolean utility =
                    entry.id.equals(PopularityLayout.ALL_APPS) || entry.id.equals("input-settings");
            label.setText(entry.name);
            number.setText(Long.toString(count));
            number.setVisibility(utility ? View.GONE : View.VISIBLE);
            if (changed || icon.getDrawable() == null) {
                Drawable drawable = entry.icon == null ? getDrawable(R.drawable.input) : entry.icon;
                Drawable.ConstantState state = drawable.getConstantState();
                icon.setImageDrawable(
                        state == null ? drawable : state.newDrawable(getResources()).mutate());
            }
            setContentDescription(
                    entry.name
                            + (pins.contains(entry.id) ? ", pinned" : "")
                            + (utility
                                    ? ""
                                    : ", " + count + " " + getString(R.string.open_count_label))
                            + ", hold OK for options");
        }
    }

    private void launchEntry(Entry entry) {
        try {
            startActivity(entry.intent);
            overridePendingTransition(0, 0);
            if (!entry.id.equals("input-settings")) {
                popularity.recordOpen(entry.id);
                savePopularity();
            }
        } catch (ActivityNotFoundException | SecurityException e) {
            unavailable();
        }
    }

    protected boolean launchControl(Intent intent) {
        try {
            startActivity(intent);
            overridePendingTransition(0, 0);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            unavailable();
            return false;
        }
    }

    private void unavailable() {
        Toast.makeText(this, "Shortcut unavailable", Toast.LENGTH_SHORT).show();
    }

    private void showLauncherOptions() {
        if (!ready) return;
        new AlertDialog.Builder(this)
                .setTitle("Home")
                .setItems(
                        new String[] {"Reset open counts"},
                        (d, n) ->
                                new AlertDialog.Builder(this)
                                        .setTitle("Reset all open counts?")
                                        .setPositiveButton(
                                                "Reset",
                                                (dialog, which) -> {
                                                    popularity.reset();
                                                    savePopularity();
                                                    Toast.makeText(
                                                                    this,
                                                                    "Counts reset for the next Home"
                                                                            + " visit",
                                                                    Toast.LENGTH_SHORT)
                                                            .show();
                                                })
                                        .setNegativeButton("Cancel", null)
                                        .show())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void appOptions(Entry entry) {
        boolean pinned = pins.contains(entry.id);
        List<String> options = new ArrayList<>();
        options.add(pinned ? "Unpin from Home" : "Pin to Home");
        if (!entry.id.startsWith("input:")) {
            options.add("Hide app");
            options.add("App info");
        }
        new AlertDialog.Builder(this)
                .setTitle(entry.name)
                .setItems(
                        options.toArray(new String[0]),
                        (dialog, which) -> {
                            switch (options.get(which)) {
                                case "Unpin from Home":
                                    pins.remove(entry.id);
                                    break;
                                case "Pin to Home":
                                    pins.add(entry.id);
                                    hidden.remove(entry.id);
                                    break;
                                case "Hide app":
                                    if (!hidden.contains(entry.id)) hidden.add(entry.id);
                                    pins.remove(entry.id);
                                    break;
                                case "App info":
                                    launchControl(
                                            new Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.parse("package:" + entry.id)));
                                    return;
                                default:
                                    return;
                            }
                            saveLists();
                            Toast.makeText(
                                            this,
                                            "Saved for the next Home visit",
                                            Toast.LENGTH_SHORT)
                                    .show();
                            if (page != 0) buildLibrary();
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void manageHidden() {
        List<Entry> entries = new ArrayList<>();
        for (Entry e : catalog.apps) if (hidden.contains(e.id)) entries.add(e);
        if (entries.isEmpty()) {
            Toast.makeText(this, "No hidden apps", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[entries.size()];
        for (int i = 0; i < names.length; i++) names[i] = entries.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle("Show app")
                .setItems(
                        names,
                        (d, n) -> {
                            hidden.remove(entries.get(n).id);
                            saveLists();
                            buildLibrary();
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private List<String> readList(String key) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < a.length(); i++)
                if (!out.contains(a.getString(i))) out.add(a.getString(i));
        } catch (JSONException ignored) {
        }
        return out;
    }

    protected final void saveLists() {
        prefs.edit()
                .putString("pins", new JSONArray(pins).toString())
                .putString("hidden", new JSONArray(hidden).toString())
                .apply();
    }

    @Override
    public void onBackPressed() {
        if (ready) showPage(0, true);
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent event) {
        if (!ready) return super.onKeyDown(code, event);
        View focus = getCurrentFocus();
        if (code == KeyEvent.KEYCODE_MENU) {
            if (focus instanceof Tile) {
                Entry e = ((Tile) focus).entry;
                if (e.id.equals(PopularityLayout.ALL_APPS)) showLauncherOptions();
                else if (!e.id.equals("input-settings")) appOptions(e);
            } else showLauncherOptions();
            return true;
        }
        int dr = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
        int dc =
                code == KeyEvent.KEYCODE_DPAD_LEFT
                        ? -1
                        : code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
        if (page == 0 && (dr != 0 || dc != 0)) {
            if (focus instanceof Tile) {
                String id = ((Tile) focus).entry.id;
                String next = PopularityLayout.neighbor(homeNavigation, id, dr, dc);
                if (next.equals(id) && dr < 0) tabs.get(0).requestFocus();
                else if (homeTiles.containsKey(next)) homeTiles.get(next).requestFocus();
                return true;
            } else if (dr > 0 && (tabs.contains(focus) || focus == settings)) {
                focusCenter();
                return true;
            }
        }
        return super.onKeyDown(code, event);
    }

    // Collect the rendered view state only on demand for device diagnostics.
    protected final JSONObject homeDiagnostics() throws JSONException {
        JSONObject data = new JSONObject();
        data.put("ready", ready);
        data.put("started", started);
        data.put("resumed", resumed);
        data.put("page", page);
        data.put("bindings", homeBindings);
        data.put("center", renderedSnapshot == null ? "" : renderedSnapshot.centerId());
        data.put(
                "recorded",
                popularity == null
                        ? new JSONObject()
                        : new JSONObject(popularity.recordedCounts()));
        JSONArray tiles = new JSONArray();
        for (Tile tile : homeTiles.values()) {
            int[] point = new int[2];
            tile.getLocationOnScreen(point);
            JSONObject item = new JSONObject();
            item.put("id", tile.entry.id);
            item.put("name", tile.label.getText());
            item.put("count", Long.parseLong(tile.number.getText().toString()));
            item.put("focused", tile.hasFocus());
            item.put(
                    "bounds",
                    new JSONArray(
                            new int[] {
                                point[0],
                                point[1],
                                point[0] + tile.getWidth(),
                                point[1] + tile.getHeight()
                            }));
            tiles.put(item);
        }
        data.put("tiles", tiles);
        return data;
    }

    private final class Backdrop extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Bitmap wallpaper =
                BitmapFactory.decodeResource(getResources(), R.drawable.trace_bus_lines);
        private final RectF wallpaperBounds = new RectF();

        Backdrop() {
            super(BaseHomeActivity.this);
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

    private final class Wordmark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Wordmark() {
            super(BaseHomeActivity.this);
            setContentDescription("sirsean");
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cut = dp(7);
            path.reset();
            path.moveTo(0, 0);
            path.lineTo(w - cut, 0);
            path.lineTo(w, cut);
            path.lineTo(w, h);
            path.lineTo(cut, h);
            path.lineTo(0, h - cut);
            path.close();
            paint.setColor(YELLOW);
            c.drawPath(path, paint);
            paint.setColor(BG);
            paint.setTypeface(font);
            paint.setFakeBoldText(true);
            paint.setTextSize(dp(29));
            paint.setTextAlign(Paint.Align.CENTER);
            c.drawText("sirsean", w / 2, (h - paint.ascent() - paint.descent()) / 2, paint);
        }
    }

    private final class TileSurface extends View {
        boolean focused;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        TileSurface() {
            super(BaseHomeActivity.this);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cut = dp(10), inset = dp(1);
            path.reset();
            path.moveTo(inset, inset);
            path.lineTo(w - cut, inset);
            path.lineTo(w - inset, cut);
            path.lineTo(w - inset, h - inset);
            path.lineTo(cut, h - inset);
            path.lineTo(inset, h - cut);
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(focused ? YELLOW : PANEL);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(focused ? YELLOW : LINE);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(focused ? BG : YELLOW);
            c.drawRect(dp(16), h - dp(10), dp(36), h - dp(9), paint);
        }
    }
}
