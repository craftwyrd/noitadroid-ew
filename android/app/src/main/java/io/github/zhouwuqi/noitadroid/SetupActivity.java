package io.github.zhouwuqi.noitadroid;

import static io.github.zhouwuqi.noitadroid.Ui.ACCENT;
import static io.github.zhouwuqi.noitadroid.Ui.BAD;
import static io.github.zhouwuqi.noitadroid.Ui.BG;
import static io.github.zhouwuqi.noitadroid.Ui.CARD;
import static io.github.zhouwuqi.noitadroid.Ui.DIM;
import static io.github.zhouwuqi.noitadroid.Ui.GOOD;
import static io.github.zhouwuqi.noitadroid.Ui.TEXT;
import static io.github.zhouwuqi.noitadroid.Ui.WAIT;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/**
 * The launcher: mods, multiplayer and the touch controls (Pages), the settings, and the button that starts the game
 * (NoitaActivity), which is on every page. The settings begin with what the game needs (GameCheck): when something's
 * missing the launcher opens there, with what to do about each item, and checks again whenever it comes back.
 * When the app builds the game's code on the device (NativeBuild), it starts that build (BuildService) and shows its
 * progress; from GOG's installer, when it finds one, it unpacks the game first.
 * Plain framework views: touch and a gamepad (A is the confirm key, B is back) both work.
 */
public class SetupActivity extends Activity implements NativeBuild.Listener, GameDrawer.Host {
    /** An extra: true to go into the game, not to the launcher (RestartActivity). */
    static final String START = "start";

    private static final int MODS = 0, NET = 1, TOUCH = 2, SETTINGS = 3;
    private static final int[] TAB_NAMES = {R.string.tab_mods, R.string.tab_net, R.string.tab_touch, R.string.tab_settings};
    private static final String[][] TAB_ICONS = {TouchIcons.MOD, TouchIcons.NET, TouchIcons.PAD, TouchIcons.GEAR};

    private SharedPreferences prefs;
    private Pages pages;
    private Proxy proxy;
    private GameDrawer drawer;
    private TouchEditor editor;
    private FrameLayout page, editorBack;
    private final Button[] tabs = new Button[4];
    private TextView summary, summaryMods, progress;
    private Button go;
    private LinearLayout rows;
    private GameCheck check;
    private boolean ready, wasRunning, shownBusy, starting;
    private int tab, settingsScroll, progressColor = TEXT;
    private String progressText = "";
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {  // the elapsed time, while a build runs
        @Override
        public void run() {
            onStatus(NativeBuild.STATUS);
            if (NativeBuild.STATUS.running) ticker.postDelayed(this, 1000);
        }
    };

    /** Its strings in the app's language (Lang: English unless Chinese was picked), not the system's. */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (NoitaActivity.running) {  // the app's icon while the game is up: back to it
            startGame();
            return;
        }
        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        boolean ready = new GameCheck(this).ready() && !BuildService.running();
        if (savedInstanceState == null && ready && getIntent().getBooleanExtra(START, false)) {
            startGame();  // the game starting itself again, or after an import
            return;
        }
        tab = savedInstanceState != null ? savedInstanceState.getInt("tab") : ready ? prefs.getInt("tab", MODS) : SETTINGS;
        pages = new Pages(this);
        proxy = new Proxy(this, this::roomChanged);
        setContentView(layout());
        WindowInsetsController bars = getWindow().getInsetsController();
        if (bars != null) {
            bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsets.Type.systemBars());
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
    }

    /** Also back from Android's settings, or from copying the game or a mod over USB: everything's checked again. */
    @Override
    protected void onResume() {
        super.onResume();
        if (pages == null || isFinishing()) return;
        pages.reload();
        if (Online.isOn(this)) proxy.bind();
        show();
        NativeBuild.listen(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (proxy != null) proxy.unbind();
        starting = false;
        NativeBuild.unlisten(this);
        ticker.removeCallbacks(tick);
    }

    private void startGame() {
        startActivity(new Intent(this, NoitaActivity.class));
        finish();
        overridePendingTransition(0, 0);
    }

    /** The start button. */
    private void go() {
        if (!ready) {
            openTab(SETTINGS);
            return;
        }
        boolean online = Online.isOn(this);
        String problem = online ? pages.onlineProblem() : null;
        if (problem != null) {
            toast(problem);
            openTab(NET);
            return;
        }
        try {
            pages.store().prepare(online);
        } catch (java.io.IOException e) {
            toast(getString(R.string.mods_failed, e.getMessage()));
            return;
        }
        if (!online) {
            launch();
            return;
        }
        starting = true;  // the save of the room's run goes in first, and another run's out
        showSummary();
        proxy.prepare(result -> {
            starting = false;
            showSummary();
            if (result.startsWith("!")) toast(getString(R.string.net_save_failed, result.substring(1)));
            else launch();
        });
    }

    private void launch() {
        if (NoitaActivity.started) restart(true);  // the game was up in this process, and can't start in it again
        else startGame();
    }

    // --- the multiplayer room

    Proxy proxy() {
        return proxy;
    }

    /** Playing alone again leaves the room. */
    void setOnline(boolean on) {
        Online.setOn(this, on);
        if (on) proxy.bind();
        else proxy.leave();
        show();
    }

    void joinRoom() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);  // the room's, while playing
        }
        proxy.join();
    }

    private void roomChanged() {
        if (tab == NET) show();
        else showSummary();
    }

    private void openTab(int t) {
        tab = t;
        prefs.edit().putInt("tab", t).apply();
        show();
    }

    void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    /** Everything on the screen again, as things are now. */
    void show() {
        check = new GameCheck(this);
        check.hideFromGallery(this);
        ready = check.ready() && !BuildService.running() && !NativeBuild.STATUS.running;
        showSummary();
        for (int i = 0; i < tabs.length; i++) {
            boolean on = i == tab;
            tabs[i].setTextColor(on ? TEXT : DIM);
            tabs[i].setBackground(Ui.selectable(this, on ? 0xff2a2533 : 0, false));
            Drawable icon = Pages.icon(this, TAB_ICONS[i], on ? 0 : WAIT);
            icon.setBounds(0, 0, dp(26), dp(26));
            tabs[i].setCompoundDrawablesRelative(icon, null, null, null);
        }
        java.util.List<View> focusables = page.getFocusables(View.FOCUS_FORWARD);
        int focus = focusables.indexOf(getCurrentFocus());  // a gamepad's place on the page
        page.removeAllViews();
        switch (tab) {
            case NET: page.addView(pages.online()); break;
            case TOUCH: page.addView(pages.touch()); break;
            case SETTINGS: page.addView(settings()); break;
            default: page.addView(pages.mods());
        }
        focusables = page.getFocusables(View.FOCUS_FORWARD);
        if (focus >= 0 && focus < focusables.size()) focusables.get(focus).requestFocus();
    }

    /** Beside the start button: how the game will start. */
    void showSummary() {
        boolean online = Online.isOn(this);
        int on = 0;
        for (ModStore.Mod m : pages.store().mods()) if (m.enabled && !m.dir.equals(ModStore.ONLINE)) on++;
        summary.setText(!ready ? getString(R.string.sum_not_ready) : !online ? getString(R.string.sum_single)
                : proxy.status().inRoom() ? getString(R.string.sum_online, Online.host(this)) : getString(R.string.sum_online_unset));
        summary.setTextColor(ready ? TEXT : BAD);
        summaryMods.setText(!ready ? getString(BuildService.running() ? R.string.setup_building : R.string.sum_see_settings)
                : on == 0 ? getString(R.string.sum_no_mods) : getString(R.string.sum_mods, on));
        go.setText(starting ? R.string.net_preparing : ready || tab == SETTINGS ? R.string.start : R.string.sum_fix);
        Pages.enable(go, !starting && (ready || tab != SETTINGS));
    }

    /** The settings page. */
    private View settings() {
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        Button lang = Ui.button(this, getString(R.string.setup_language), v -> {
            Lang.set(this, Lang.other(this));
            recreate();
        });
        all.addView(pages.head(R.string.tab_settings, lang));
        progress = Ui.text(this, progressText, 13, progressColor, false);
        progress.setVisibility(progressText.isEmpty() ? View.GONE : View.VISIBLE);
        all.addView(progress, Ui.full(0, 0, 0, dp(8)));
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(rows);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> settingsScroll = y);
        int at = settingsScroll;
        scroll.post(() -> scroll.scrollTo(0, at));
        all.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        checks();

        Button export = Ui.button(this, getString(R.string.menu_export), v -> drawer.openExport());
        Button load = Ui.button(this, getString(R.string.menu_import), v -> drawer.openImport());
        boolean access = check.access == GameCheck.State.OK;
        Pages.enable(export, access);
        Pages.enable(load, access);
        setting(R.string.menu_saves, getString(R.string.menu_saves_hint), export, load);
        setting(R.string.menu_perf, getString(R.string.menu_perf_cores, getString(Perf.SPLIT.equals(Perf.cores(this)) ? R.string.perf_split
                : Perf.BOOST.equals(Perf.cores(this)) ? R.string.perf_boost : R.string.perf_system)),
                Ui.button(this, getString(R.string.set_change), v -> drawer.openAt(GameDrawer.PERF)));
        String swaps = new PadMap(this).summary();
        setting(R.string.menu_pad, swaps.isEmpty() ? getString(R.string.menu_pad_default) : getString(R.string.menu_pad_swapped, swaps),
                Ui.button(this, getString(R.string.set_change), v -> drawer.openAt(GameDrawer.PAD)));
        boolean stats = StatsOverlay.prefs(this).getBoolean("on", false);
        setting(R.string.menu_display, getString(stats ? R.string.menu_overlay_on : R.string.menu_overlay_off),
                Ui.button(this, getString(stats ? R.string.set_hide : R.string.set_show), v -> {
                    StatsOverlay.prefs(this).edit().putBoolean("on", !stats).apply();
                    show();
                }));
        return all;
    }

    private void setting(int title, String detail, Button... actions) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(8), dp(14), dp(8));
        row.setBackground(Ui.rounded(this, CARD, 0, 0));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, getString(title), 16, TEXT, true));
        texts.addView(Ui.text(this, detail, 13, DIM, false));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        for (Button b : actions) row.addView(b, Ui.wrap(dp(8), 0, 0, 0));
        rows.addView(row, Ui.full(0, 0, 0, dp(8)));
    }

    // --- the touch controls' layout editor, over everything

    void editTouch() {
        editor.show(this);
        editorBack.setVisibility(View.VISIBLE);
    }

    private void endEdit() {
        editor.hide();
        editorBack.setVisibility(View.GONE);
        show();
    }

    // --- a mod to import

    void pickMod() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/zip", "application/x-zip-compressed",
                        "application/octet-stream"});
        pick(i, PICK_MOD);
    }

    // --- GameDrawer.Host: its pages for the saves, the cores and the gamepad, with no game running

    @Override
    public void hold(boolean on) {
    }

    @Override
    public void pick(Intent intent, int requestCode) {
        try {
            startActivityForResult(intent, requestCode);
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.pick_no_picker));
        }
    }

    @Override
    public void restart(boolean intoGame) {
        startActivity(new Intent(this, RestartActivity.class).putExtra(START, intoGame));
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    @Override
    public void gameFocus() {  // it closed: what it changed
        pages.reload();
        show();
    }

    @Override
    public void setCores(String mode) {
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (editorBack != null && editorBack.getVisibility() == View.VISIBLE
                && (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B || k == KeyEvent.KEYCODE_ESCAPE)) {
            if (e.getAction() == KeyEvent.ACTION_UP) endEdit();
            return true;
        }
        if (drawer != null && drawer.isShown() && drawer.onKey(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    /** The settings page's first rows: what the game needs. */
    private void checks() {
        if (Environment.isExternalStorageManager()) {
            GameCheck.gameDir(this).mkdirs();  // so it's there to copy into, over USB too
        }
        boolean busy = BuildService.running() || NativeBuild.STATUS.running;
        shownBusy = busy;
        Button first = null;

        first = row(check.access, R.string.access_title, check.access == GameCheck.State.OK
                ? getString(R.string.access_ok, check.home.getPath())
                : getString(R.string.access_missing), check.access == GameCheck.State.OK ? 0 : R.string.access_action,
                v -> openAccessSettings(), first);

        String files;
        int filesAction = 0;
        View.OnClickListener onFiles = null;
        switch (check.files) {
            case WAITING: files = getString(R.string.files_waiting); break;
            case WRONG: files = getString(R.string.files_incomplete, Formatter.formatFileSize(this, check.wakSize),
                    Formatter.formatFileSize(this, check.wakExpected)); break;
            case MISSING:
                if (check.missing.size() == GameCheck.REQUIRED.length) {
                    files = getString(check.buildsOnDevice ? R.string.files_missing_all_or_installer
                            : R.string.files_missing_all, check.gameDir.getPath());
                } else {
                    files = getString(R.string.files_missing_some, check.gameDir.getPath(),
                            String.join(", ", check.missing));
                }
                if (filesAction == 0 && check.buildsOnDevice && !busy) {
                    filesAction = R.string.choose_file;
                    onFiles = v -> pickFile();
                }
                break;
            default:
                files = getString(R.string.files_ok, check.gameDir.getPath());
        }
        Button filesButton = row(check.files, R.string.files_title, files, filesAction, onFiles, null);
        if (first == null && check.files != GameCheck.State.OK) first = filesButton;  // not "delete the installer"

        row(check.version, R.string.version_title, check.version == GameCheck.State.WRONG
                ? getString(R.string.version_wrong, check.wrongFile, GameCheck.STEAM_BUILD)
                : check.version == GameCheck.State.OK ? getString(R.string.version_ok, GameCheck.STEAM_BUILD)
                : getString(R.string.version_waiting), 0, null, null);

        if (check.buildsOnDevice) {
            String code;
            switch (check.nativeCode) {
                case OK: code = getString(R.string.native_ok); break;
                case WAITING: code = getString(R.string.native_waiting); break;
                default:
                    code = getString(check.need == NativeBuild.Need.OLD ? R.string.native_old
                            : check.need == NativeBuild.Need.OTHER_GAME ? R.string.native_other
                            : R.string.native_missing);
            }
            boolean canBuild = check.nativeCode == GameCheck.State.MISSING && !busy;
            first = row(busy ? GameCheck.State.WAITING : check.nativeCode, R.string.native_title, code,
                    canBuild ? R.string.native_action : 0, v -> confirmBuild(null), first);
        }

        String sound;
        int soundAction = 0;
        View.OnClickListener onSound = null;
        Button site = null;
        if (check.sound == GameCheck.State.OK) {
            sound = getString(check.fmodBundled ? R.string.sound_ok : R.string.sound_imported, check.fmodVersion);
        } else if (!check.fmodImports) {
            sound = getString(R.string.sound_missing);
        } else if (check.fmodArchive != null) {
            File archive = check.fmodArchive;
            sound = getString(R.string.sound_archive, archive.getName(), archive.getParent());
            soundAction = R.string.sound_import;
            onSound = v -> importFmod(Uri.fromFile(archive), archive.getName());
        } else {
            sound = getString(R.string.sound_missing_device);
            soundAction = R.string.choose_file;
            onSound = v -> pickFile();
            site = Ui.button(this, getString(R.string.sound_site), v -> openFmodSite());
        }
        if (busy || importing) soundAction = 0;
        row(check.sound, R.string.sound_title, sound, soundAction, onSound, null, site);

        if (busy) {
            setting(R.string.native_title, getString(R.string.setup_building),
                    Ui.button(this, getString(R.string.build_cancel), v -> BuildService.cancel()));
        }
        if (first != null) first.requestFocus();
    }

    // --- building

    boolean canBuild() {
        return check.files == GameCheck.State.OK && check.version == GameCheck.State.OK && !BuildService.running()
                && !NativeBuild.STATUS.running;
    }

    /** Before the first build: what it takes (time, heat, the charger), then BuildService. */
    void confirmBuild(File installer) {
        // plugged in, not BatteryManager.isCharging(): that one is only true while the level goes up, which on a
        // computer's USB port, with the device busy, it may not
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        boolean plugged = battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        String text = getString(installer != null ? R.string.build_confirm_installer : R.string.build_confirm)
                + (plugged ? "" : "\n\n" + getString(R.string.build_confirm_charger));
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.build_confirm_title)
                .setMessage(text)
                .setPositiveButton(R.string.build_confirm_go, (dialog, which) -> startBuild(installer))
                .setNegativeButton(R.string.cancel, null)
                .create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus();
    }

    private void startBuild(File installer) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);  // the progress, outside
        }
        BuildService.start(this, installer);
        wasRunning = true;
        message("", TEXT);
        openTab(SETTINGS);  // where its progress shows
    }

    /** BuildService's progress (main thread). */
    @Override
    public void onStatus(NativeBuild.Status s) {
        if (pages == null) return;
        if (s.running) {
            long secs = (System.currentTimeMillis() - s.startedAt) / 1000;
            message(getString(R.string.build_progress, BuildService.stageLabel(this, s.stage),
                    s.permille / 10, secs / 60, secs % 60), TEXT);
            wasRunning = true;
            if (!shownBusy) show();  // the service started after this screen was drawn
            ticker.removeCallbacks(tick);
            ticker.postDelayed(tick, 1000);
        } else if (wasRunning) {  // just finished
            wasRunning = false;
            ticker.removeCallbacks(tick);
            if (s.failed) {
                message(getString(R.string.build_failed, s.error), BAD);
            } else if (s.done) {
                long secs = (System.currentTimeMillis() - s.startedAt) / 1000;
                message(getString(R.string.build_done, secs / 60, secs % 60), GOOD);
                pages.reload();  // which mods' DLLs it has now
            } else {
                message(getString(R.string.build_cancelled), DIM);
            }
            show();
        }
    }

    // --- files the user picks: GOG's installer, noita.exe in a game folder, FMOD's download

    private static final int PICK = 2, PICK_MOD = 3;

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(i, PICK);
        } catch (ActivityNotFoundException e) {
            message(getString(R.string.pick_no_picker), BAD);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (drawer == null || drawer.onResult(requestCode, resultCode, data)) return;
        if (requestCode == PICK_MOD && resultCode == RESULT_OK && data != null && data.getData() != null) {
            pages.importMod(data.getData(), displayName(data.getData()));
            return;
        }
        if (requestCode != PICK || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        String name = displayName(uri);
        if (FmodImport.isArchive(name)) {
            importFmod(uri, name);
            return;
        }
        boolean exe = name.equalsIgnoreCase("noita.exe");
        if (!exe) {
            message(getString(R.string.pick_unknown, name), BAD);
            return;
        }
        File f = pathOf(uri, name);  // both need a path: innoextract and the game read files, not streams
        if (f == null || !f.isFile()) {
            message(getString(R.string.pick_no_path, name), BAD);
        } else {
            File dir = f.getParentFile();
            GameCheck.setGameDir(this, dir.equals(new File(GameCheck.home(), "Noita")) ? null : dir);
            show();
        }
    }

    private String displayName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException e) {  // a provider that can't say
        }
        String last = uri.getLastPathSegment();
        return last == null ? "" : last.substring(last.lastIndexOf('/') + 1);
    }

    /**
     * The file a picked document is, when the app can see it as a file (it has all-files access): the storage's own
     * documents name volume and path; Downloads' sometimes give the path; else, the same name in Download.
     */
    private static File pathOf(Uri uri, String name) {
        try {
            String id = android.provider.DocumentsContract.getDocumentId(uri);
            if ("com.android.externalstorage.documents".equals(uri.getAuthority()) && id.contains(":")) {
                String volume = id.substring(0, id.indexOf(':')), rel = id.substring(id.indexOf(':') + 1);
                File base = volume.equalsIgnoreCase("primary") ? Environment.getExternalStorageDirectory()
                        : new File("/storage/" + volume);
                return new File(base, rel);
            }
            if (id.startsWith("raw:")) return new File(id.substring(4));
        } catch (IllegalArgumentException e) {  // not a document
        }
        File inDownload = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                name);
        return inDownload.isFile() ? inDownload : null;
    }

    // --- FMOD

    private static final String FMOD_SITE = "https://www.fmod.com/download";
    private boolean importing;

    /** FMOD's own download page: the user signs in there and accepts its license; the app never fetches FMOD. */
    private void openFmodSite() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(FMOD_SITE)));
        } catch (ActivityNotFoundException e) {
            message(getString(R.string.sound_no_browser, FMOD_SITE), BAD);
        }
    }

    /** FmodImport, off the main thread; then the app restarts, so its class loader has FMOD's classes (AppFactory). */
    private void importFmod(Uri uri, String name) {
        importing = true;
        message(getString(R.string.fmod_importing, name), ACCENT);
        show();
        Context app = getApplicationContext();
        new Thread(() -> {
            String error = null;
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException(name);
                FmodImport.importFrom(Lang.wrap(app), in);
            } catch (Exception e) {
                error = e.getMessage() != null ? e.getMessage() : e.toString();
                android.util.Log.e("noitadroid", "FMOD import", e);
            }
            String failure = error;
            runOnUiThread(() -> {
                importing = false;
                if (failure != null) {
                    message(getString(R.string.fmod_failed, failure), BAD);
                    show();
                } else {
                    restart(false);
                }
            });
        }, "fmod").start();
    }

    // --- the installer, after it's unpacked

    private void confirmDelete(File installer) {
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.installer_delete_title)
                .setMessage(getString(R.string.installer_delete_text, installer.getName(),
                        Formatter.formatFileSize(this, installer.length()), installer.getParent()))
                .setPositiveButton(R.string.installer_delete_go, (dialog, which) -> {
                    if (!installer.delete()) message(getString(R.string.installer_delete_failed), BAD);
                    show();
                })
                .setNegativeButton(R.string.cancel, null)
                .create();
        d.show();
        d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }

    private void message(String text, int color) {
        progressText = text;
        progressColor = color;
        if (progress == null) return;
        progress.setTextColor(color);
        progress.setText(text);
        progress.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void openAccessSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (ActivityNotFoundException e) {  // some builds of Android only have the list of all apps
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    // --- views

    private View layout() {
        FrameLayout all = new FrameLayout(this);
        all.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        all.addView(root);
        // Android 15 draws apps under the camera's cutout and the keyboard; the editor stays full-screen, as the game is.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets in = insets.getInsets(WindowInsets.Type.displayCutout() | WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(in.left, in.top, in.right, in.bottom);
            return insets;
        });

        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setBackgroundColor(Ui.PANEL);
        rail.setPadding(dp(14), dp(14), dp(10), dp(8));
        TextView name = Ui.text(this, "noitadroid", 18, ACCENT, true);
        rail.addView(name, Ui.full(dp(8), 0, 0, dp(10)));
        for (int i = 0; i < tabs.length; i++) {
            int t = i;
            Button b = Ui.button(this, getString(TAB_NAMES[i]), v -> openTab(t));
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            b.setPadding(dp(10), 0, dp(6), 0);
            b.setCompoundDrawablePadding(dp(12));
            b.setSingleLine(true);
            tabs[i] = b;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
            p.bottomMargin = dp(4);
            rail.addView(b, p);
        }
        ScrollView railScroll = new ScrollView(this);  // a small screen
        railScroll.setFillViewport(true);
        railScroll.addView(rail);
        root.addView(railScroll, new LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        page = new FrameLayout(this);
        page.setPadding(dp(18), dp(12), dp(20), 0);
        right.addView(page, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        View line = new View(this);
        line.setBackgroundColor(0xff2f2939);
        right.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(dp(18), dp(8), dp(20), dp(8));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        summary = Ui.text(this, "", 14, TEXT, true);
        summaryMods = Ui.text(this, "", 12, DIM, false);
        texts.addView(summary);
        texts.addView(summaryMods);
        foot.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        go = Ui.button(this, "", v -> go());
        go.setTextColor(0xff2a1638);
        go.setTextSize(17);
        go.setTypeface(Typeface.DEFAULT_BOLD);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_pressed}, Ui.rounded(this, 0xfff2963a, 0, 0));
        bg.addState(new int[] {android.R.attr.state_focused}, Ui.rounded(this, ACCENT, dp(3), TEXT));
        bg.addState(new int[] {}, Ui.rounded(this, ACCENT, 0, 0));
        go.setBackground(bg);
        foot.addView(go, new LinearLayout.LayoutParams(dp(208), dp(48)));
        right.addView(foot);
        root.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));

        editorBack = new FrameLayout(this);
        editorBack.addView(Pages.gameBackdrop(this));
        editorBack.setClickable(true);
        editorBack.setVisibility(View.GONE);
        TouchOverlay touch = new TouchOverlay(this, pages.controls(), false);
        editorBack.addView(touch, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        editor = new TouchEditor(this, editorBack, pages.controls(), touch, this::endEdit);
        all.addView(editorBack);

        FrameLayout over = new FrameLayout(this);
        all.addView(over);
        drawer = new GameDrawer(this, over, this, new PadMap(this), null, null, null);
        return all;
    }

    /** One checked item: its state, what it is, what to do; with an action button, which it returns. */
    private Button row(GameCheck.State state, int title, String detail, int action, View.OnClickListener onAction,
                       Button first) {
        return row(state, title, detail, action, onAction, first, null);
    }

    /** other: a second button, before the action's (or null). */
    private Button row(GameCheck.State state, int title, String detail, int action, View.OnClickListener onAction,
                       Button first, Button other) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setBackground(Ui.rounded(this, CARD, 0, 0));
        String mark;
        int color;
        switch (state) {
            case OK: mark = "✓"; color = GOOD; break;
            case MISSING: case WRONG: mark = "✕"; color = BAD; break;
            case INFO: mark = "i"; color = ACCENT; break;
            default: mark = "…"; color = WAIT;
        }
        TextView glyph = Ui.text(this, mark, 22, color, true);
        glyph.setGravity(Gravity.CENTER);
        row.addView(glyph, new LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, getString(title), 16, TEXT, true));
        texts.addView(Ui.text(this, detail, 13, DIM, false), Ui.wrap(0, dp(2), 0, 0));
        LinearLayout.LayoutParams grow = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        grow.leftMargin = dp(8);
        row.addView(texts, grow);
        if (other != null) row.addView(other, Ui.wrap(dp(12), 0, 0, 0));
        Button b = null;
        if (action != 0) {
            b = Ui.button(this, getString(action), onAction);
            row.addView(b, Ui.wrap(dp(12), 0, 0, 0));
        }
        rows.addView(row, Ui.full(0, 0, 0, dp(10)));
        return first != null ? first : b;
    }

    private int dp(int v) {
        return Ui.dp(this, v);
    }
}
