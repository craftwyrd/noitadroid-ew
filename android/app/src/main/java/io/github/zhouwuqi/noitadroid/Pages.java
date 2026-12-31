package io.github.zhouwuqi.noitadroid;

import static io.github.zhouwuqi.noitadroid.Ui.ACCENT;
import static io.github.zhouwuqi.noitadroid.Ui.BAD;
import static io.github.zhouwuqi.noitadroid.Ui.CARD;
import static io.github.zhouwuqi.noitadroid.Ui.DIM;
import static io.github.zhouwuqi.noitadroid.Ui.GOOD;
import static io.github.zhouwuqi.noitadroid.Ui.TEXT;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * The launcher's pages besides its settings (SetupActivity): the mods, multiplayer and the touch controls. Each is
 * built again whenever something on it changes (SetupActivity.show).
 */
final class Pages {
    private static final int[] EMBERS = {0xFFFFF4C4, 0xFFFFDD73, 0xFFFFB443, 0xFFFF8A3A, 0xFFF2603F};

    private final SetupActivity a;
    private final TouchControls controls;
    private ModStore store;
    private String selected;  // the mod whose details show
    private int modScroll, touchScroll;
    private boolean unpacking;
    private boolean checking, installing;  // the online mod's newest version; the mod itself
    private String latest, updateError;  // what the check found; why it or the install failed
    private LinearLayout updateBox;  // where that shows

    Pages(SetupActivity a) {
        this.a = a;
        controls = new TouchControls(a);
    }

    TouchControls controls() {
        return controls;
    }

    // --- mods

    ModStore store() {
        if (store == null) store = new ModStore(a);
        return store;
    }

    /** Reads the mods again: the folder or the save may have changed. */
    void reload() {
        store = null;
    }

    /** Why multiplayer can't start, or null. */
    String onlineProblem() {
        String problem = modProblem();
        if (problem != null) return problem;
        Proxy.Status room = a.proxy().status();
        return !room.inRoom() ? a.getString(R.string.net_join_first) : room.ready ? null : a.getString(R.string.net_waiting);
    }

    /** Why this app or its mod can't play multiplayer at all, or null. */
    private String modProblem() {
        if (!Proxy.available(a)) return a.getString(R.string.net_no_proxy);
        ModStore.Mod ew = store().online();
        if (ew == null) return a.getString(R.string.net_no_mod, new File(GameCheck.gameDir(a), "mods").getPath());
        if (!ew.unsupported.isEmpty()) return a.getString(R.string.net_wrong_mod, onlineBuilt());
        if (store().needsBuild) return a.getString(R.string.net_need_build);
        return null;
    }

    View mods() {
        LinearLayout page = column();
        Button add = Ui.button(a, a.getString(unpacking ? R.string.mods_importing : R.string.mods_import), v -> a.pickMod());
        add.setEnabled(!unpacking && android.os.Environment.isExternalStorageManager());
        page.addView(head(R.string.tab_mods, add));
        List<ModStore.Mod> mods = store().mods();
        if (mods.isEmpty()) {
            page.addView(Ui.text(a, a.getString(R.string.mods_none, new File(GameCheck.gameDir(a), "mods").getPath()), 14, DIM, false));
            return page;
        }
        ModStore.Mod current = mods.get(0);
        for (ModStore.Mod m : mods) if (m.dir.equals(selected)) current = m;

        LinearLayout list = column();
        for (ModStore.Mod m : mods) list.addView(modRow(m, m == current), Ui.full(0, 0, 0, dp(6)));
        ScrollView scroll = scroll(list);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> modScroll = y);
        int at = modScroll;
        scroll.post(() -> scroll.scrollTo(0, at));
        page.addView(columns(scroll, modDetails(current, mods), 1f, 0.62f), fill());
        return page;
    }

    private View modRow(ModStore.Mod m, boolean current) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(7), dp(10), dp(7));
        row.setMinimumHeight(dp(56));
        row.setBackground(Ui.selectable(a, CARD, current));
        row.setFocusable(true);
        row.setOnClickListener(v -> {
            selected = m.dir;
            a.show();
        });
        LinearLayout texts = column();
        TextView name = Ui.text(a, m.name, 15, TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        boolean online = m.dir.equals(ModStore.ONLINE);
        String note = !m.unsupported.isEmpty() ? a.getString(R.string.mod_note_dll) : online ? a.getString(R.string.mod_note_online)
                : m.fullAccess ? a.getString(R.string.mod_note_full) : m.dir;
        texts.addView(Ui.text(a, note, 12, m.unsupported.isEmpty() ? DIM : BAD, false));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        boolean on = online ? Online.isOn(a) : m.enabled;
        Switch toggle = toggle(on, (b, now) -> {
            if (now && m.fullAccess) {
                b.setChecked(false);
                confirm(a.getString(R.string.mod_full_title, m.name), a.getString(R.string.mod_full_text),
                        R.string.mod_full_go, () -> change(() -> store().setEnabled(m, true)));
            } else {
                change(() -> store().setEnabled(m, now));
            }
        });
        toggle.setContentDescription(m.name);
        toggle.setEnabled(!online && (on || m.unsupported.isEmpty()));  // one that's on anyway can be turned off
        if (!toggle.isEnabled()) toggle.setAlpha(0.45f);
        row.addView(toggle, Ui.wrap(dp(8), 0, 0, 0));
        return row;
    }

    private View modDetails(ModStore.Mod m, List<ModStore.Mod> mods) {
        LinearLayout pane = pane();
        LinearLayout texts = column();
        texts.addView(Ui.text(a, m.name, 16, TEXT, true));
        texts.addView(Ui.text(a, "mods/" + m.dir, 12, DIM, false));
        if (!m.description.isEmpty()) texts.addView(Ui.text(a, m.description, 13, TEXT, false), Ui.full(0, dp(8), 0, 0));
        if (!m.unsupported.isEmpty()) {
            texts.addView(Ui.text(a, a.getString(R.string.mod_dll_missing, String.join(", ", m.unsupported)), 13, BAD, false),
                    Ui.full(0, dp(8), 0, 0));
        } else if (m.dlls > 0) {
            texts.addView(Ui.text(a, a.getString(R.string.mod_dll_ok, m.dlls), 13, GOOD, false), Ui.full(0, dp(8), 0, 0));
        }
        if (m.fullAccess) {
            texts.addView(Ui.text(a, a.getString(R.string.mod_full_hint), 12, DIM, false), Ui.full(0, dp(8), 0, 0));
        }
        pane.addView(scroll(texts), fill());
        int i = mods.indexOf(m);
        Button up = small(R.string.mod_up, v -> change(() -> store().move(m, -1)));
        Button down = small(R.string.mod_down, v -> change(() -> store().move(m, 1)));
        Button delete = small(R.string.mod_delete, v -> confirm(a.getString(R.string.mod_delete_title, m.name),
                a.getString(R.string.mod_delete_text, m.dir), R.string.mod_delete, () -> change(() -> store().delete(m))));
        delete.setTextColor(BAD);
        enable(up, i > 0);
        enable(down, i < mods.size() - 1);
        pane.addView(equal(up, down, delete), Ui.full(0, dp(8), 0, 0));
        return pane;
    }

    private interface Change {
        void run() throws IOException;
    }

    private void change(Change c) {
        try {
            c.run();
        } catch (IOException e) {
            reload();
            a.toast(a.getString(R.string.mods_failed, e.getMessage()));
        }
        a.show();
    }

    /** A zip the user picked. */
    void importMod(Uri uri, String zipName) {
        ModStore s = store();
        unpacking = true;
        a.show();
        new Thread(() -> {
            ModStore.Import[] got = {null};
            String[] error = {null};
            try (InputStream in = a.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException(zipName);
                got[0] = s.unpack(in, zipName);
                if (got[0] == null) error[0] = a.getString(R.string.mods_not_mod);
            } catch (IOException | RuntimeException e) {
                error[0] = String.valueOf(e.getMessage());
            }
            a.runOnUiThread(() -> {
                unpacking = false;
                if (error[0] != null) {
                    a.toast(a.getString(R.string.mods_failed, error[0]));
                } else if (got[0].replaces) {
                    new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle(a.getString(R.string.mods_replace_title, got[0].dir))
                            .setMessage(R.string.mods_replace_text)
                            .setPositiveButton(R.string.mods_replace_go, (d, w) -> added(s, got[0]))
                            .setNegativeButton(R.string.cancel, (d, w) -> s.cancelImport())
                            .setOnCancelListener(d -> s.cancelImport())
                            .show();
                } else {
                    added(s, got[0]);
                    return;
                }
                a.show();
            });
        }, "noitadroid-mod").start();
    }

    private void added(ModStore s, ModStore.Import i) {
        change(() -> {
            s.finish(i);
            selected = i.dir;
            reload();
        });
    }

    // --- multiplayer

    View online() {
        LinearLayout page = column();
        boolean on = Online.isOn(a);
        Proxy.Status room = a.proxy().status();
        View mode = choice(on ? 1 : 0, i -> a.setOnline(i == 1), R.string.net_single, R.string.net_multi);
        page.addView(head(R.string.tab_net, mode));
        if (!on) {
            LinearLayout pane = pane();
            pane.addView(Ui.text(a, a.getString(R.string.net_single_title), 16, TEXT, true));
            pane.addView(Ui.text(a, a.getString(R.string.net_single_text), 13, DIM, false), Ui.full(0, dp(6), 0, 0));
            page.addView(pane, Ui.full(0, 0, 0, 0));
            return page;
        }
        LinearLayout steps = pane();
        steps.addView(Ui.text(a, a.getString(R.string.net_steps_title), 16, TEXT, true));
        steps.addView(Ui.text(a, a.getString(R.string.net_steps, onlineBuilt()), 13, DIM, false), Ui.full(0, dp(6), 0, 0));
        LinearLayout right = column();
        if (Proxy.available(a) && store().onlineBuilt != null) {
            if (latest == null && updateError == null && !checking) checkUpdate();  // once, when the page first shows
            updateBox = column();
            showUpdate();
            right.addView(updateBox, Ui.full(0, 0, 0, dp(10)));
        }
        if (Proxy.available(a) && store().needsBuild) {  // the next step: first, once the mod is there
            right.addView(build(), store().onlineFits() ? 0 : right.getChildCount(), Ui.full(0, 0, 0, dp(10)));
        }
        right.addView(steps);
        page.addView(columns(scroll(room.idle() ? joinRoom(room) : room(room)), scroll(right), 1f, 0.75f), fill());
        return page;
    }

    /** The game's code as built has no multiplayer: build it again, once the mod is there. */
    private View build() {
        LinearLayout pane = pane();
        pane.addView(Ui.text(a, a.getString(R.string.net_build_title), 16, TEXT, true));
        pane.addView(Ui.text(a, a.getString(store().onlineFits() ? R.string.net_build_text : R.string.net_build_mod_first, onlineBuilt()),
                13, DIM, false), Ui.full(0, dp(4), 0, 0));
        Button go = small(R.string.native_action, v -> a.confirmBuild(null));
        enable(go, store().onlineFits() && !installing && a.canBuild());
        pane.addView(go, Ui.full(0, dp(8), 0, 0));
        return pane;
    }

    private String onlineBuilt() {
        String v = store().onlineBuilt;
        return v == null ? "?" : v;
    }

    /**
     * The online mod's version here, the one this app can play, and the newest there is. In a room the mod stays as it
     * is: the proxy has put the players' looks in its folder.
     */
    private View update() {
        String needs = store().onlineBuilt, has = store().onlineVersion();
        ModStore.Mod ew = store().online();
        boolean fits = ew != null && ew.unsupported.isEmpty() && needs.equals(has);
        LinearLayout pane = pane();
        pane.addView(Ui.text(a, a.getString(R.string.upd_title), 16, TEXT, true));
        pane.addView(Ui.text(a, a.getString(R.string.upd_versions, ew == null ? a.getString(R.string.upd_none)
                : has == null ? "?" : has, needs), 13, fits ? DIM : BAD, false), Ui.full(0, dp(4), 0, 0));
        boolean old = latest != null && ModUpdate.newer(latest, needs);
        String state = installing ? a.getString(R.string.upd_installing, needs) : checking ? a.getString(R.string.upd_checking)
                : updateError != null ? updateError : old ? a.getString(R.string.upd_new_app, latest, needs)
                : fits ? a.getString(R.string.upd_newest) : a.getString(R.string.upd_install_hint, needs);
        int color = installing || checking ? DIM : updateError != null || old ? BAD : fits ? GOOD : DIM;
        pane.addView(Ui.text(a, state, 13, color, false), Ui.full(0, dp(4), 0, 0));
        Button check = small(R.string.upd_check, v -> {
            checkUpdate();
            showUpdate();
        });
        enable(check, !checking && !installing);
        if (fits) {
            pane.addView(check, Ui.full(0, dp(8), 0, 0));
        } else {
            Button install = small(R.string.upd_install, v -> installUpdate(needs));
            install.setText(a.getString(R.string.upd_install, needs));
            enable(install, a.proxy().status().idle() && !installing && !unpacking && android.os.Environment.isExternalStorageManager());
            pane.addView(equal(install, check), Ui.full(0, dp(8), 0, 0));
        }
        return pane;
    }

    /** Only this, not the whole page: the address may be being typed. */
    private void showUpdate() {
        updateBox.removeAllViews();
        updateBox.addView(update());
    }

    private void checkUpdate() {
        checking = true;
        updateError = null;
        new Thread(() -> {
            String[] got = {null, null};
            try {
                got[0] = ModUpdate.latest();
            } catch (IOException | RuntimeException e) {
                got[1] = a.getString(R.string.upd_check_failed, reason(e));
            }
            a.runOnUiThread(() -> {
                checking = false;
                if (got[0] != null) latest = got[0];
                updateError = got[1];
                showUpdate();
            });
        }, "noitadroid-update").start();
    }

    /** The mod of this app's version, in place of the one that's there. */
    private void installUpdate(String version) {
        ModStore s = store();
        installing = unpacking = true;
        updateError = null;
        a.show();
        new Thread(() -> {
            ModStore.Import[] got = {null};
            String[] error = {null};
            try (InputStream in = ModUpdate.download(version)) {
                got[0] = s.unpack(in, ModStore.ONLINE + ".zip");
                if (got[0] == null) error[0] = a.getString(R.string.mods_not_mod);
            } catch (IOException | RuntimeException e) {
                error[0] = reason(e);
            }
            a.runOnUiThread(() -> {
                installing = unpacking = false;
                if (error[0] == null) {
                    try {
                        s.finish(got[0]);
                    } catch (IOException e) {
                        error[0] = reason(e);
                    }
                }
                if (error[0] != null) updateError = a.getString(R.string.upd_install_failed, error[0]);
                reload();
                a.show();
            });
        }, "noitadroid-update").start();
    }

    private static String reason(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    /** The name, the room's address and the button to join it. */
    private View joinRoom(Proxy.Status room) {
        LinearLayout pane = pane();
        pane.addView(Ui.text(a, a.getString(R.string.net_join_title), 16, TEXT, true));
        EditText name = field(Online.name(a), a.getString(R.string.net_name_hint), InputType.TYPE_CLASS_TEXT);
        EditText host = field(Online.host(a), "192.168.1.20", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText port = field(Online.port(a), Online.DEFAULT_PORT, InputType.TYPE_CLASS_NUMBER);
        TextView result = Ui.text(a, "", 13, DIM, false);
        Button join = Ui.button(a, a.getString(R.string.net_join), v -> a.joinRoom());
        Runnable state = () -> {
            String problem = modProblem();
            int entry = Online.problem(a);
            boolean ended = problem == null && room.error != null;
            result.setText(problem != null ? problem : ended ? (room.error.isEmpty() ? a.getString(R.string.net_ended)
                    : a.getString(R.string.net_failed, room.error)) : entry != 0 ? a.getString(entry) : "");
            result.setTextColor(problem != null || ended ? BAD : DIM);
            enable(join, problem == null && entry == 0);
        };
        TextWatcher save = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int i, int n, int m) {
            }

            @Override
            public void onTextChanged(CharSequence s, int i, int n, int m) {
            }

            @Override
            public void afterTextChanged(Editable e) {
                Online.set(a, name.getText().toString(), host.getText().toString(), port.getText().toString());
                state.run();
            }
        };
        for (EditText e : new EditText[] {name, host, port}) e.addTextChangedListener(save);
        pane.addView(labelled(R.string.net_name, name), Ui.full(0, dp(8), 0, 0));
        LinearLayout address = new LinearLayout(a);
        address.addView(labelled(R.string.net_host, host), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams narrow = new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT);
        narrow.leftMargin = dp(10);
        address.addView(labelled(R.string.net_port, port), narrow);
        pane.addView(address, Ui.full(0, dp(8), 0, 0));
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(join);
        LinearLayout.LayoutParams grow = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        grow.leftMargin = dp(12);
        line.addView(result, grow);
        pane.addView(line, Ui.full(0, dp(10), 0, 0));
        state.run();
        return pane;
    }

    /** Joining, or in the room: who's there, and whether the game may start. */
    private View room(Proxy.Status room) {
        LinearLayout pane = pane();
        pane.addView(Ui.text(a, a.getString(room.inRoom() ? R.string.net_room_title : R.string.net_connecting, Online.host(a)),
                16, TEXT, true));
        if (room.inRoom()) {
            pane.addView(Ui.text(a, a.getString(room.game ? R.string.net_playing : room.ready ? R.string.net_ready
                    : R.string.net_waiting), 13, room.ready ? GOOD : DIM, false), Ui.full(0, dp(4), 0, dp(6)));
            for (Proxy.Status.Player p : room.players) {
                String name = p.name.isEmpty() ? "…" : p.name;
                int tag = p.role.equals("host") ? R.string.net_role_host : p.role.equals("me") ? R.string.net_role_me : 0;
                LinearLayout row = new LinearLayout(a);
                row.setPadding(dp(12), dp(7), dp(12), dp(7));
                row.setBackground(Ui.rounded(a, Ui.BG, 0, 0));
                TextView who = Ui.text(a, name, 14, TEXT, false);
                who.setSingleLine(true);
                who.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(who, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                if (tag != 0) row.addView(Ui.text(a, a.getString(tag), 12, ACCENT, false));
                pane.addView(row, Ui.full(0, 0, 0, dp(4)));
            }
        }
        pane.addView(Ui.button(a, a.getString(room.inRoom() ? R.string.net_leave : R.string.cancel), v -> a.proxy().leave()),
                Ui.wrap(0, dp(8), 0, 0));
        return pane;
    }

    // --- touch controls

    View touch() {
        LinearLayout page = column();
        page.addView(head(R.string.tab_touch, choice(controls.mode() == TouchControls.ON ? 0 : controls.mode() == TouchControls.AUTO ? 1 : 2, i -> {
            controls.setMode(i == 0 ? TouchControls.ON : i == 1 ? TouchControls.AUTO : TouchControls.OFF);
            a.show();
        }, R.string.touch_mode_on, R.string.touch_mode_auto, R.string.touch_mode_off)));

        LinearLayout left = column();
        View preview = new Preview(a, controls);
        preview.setOnClickListener(v -> a.editTouch());
        left.addView(preview, Ui.full(0, 0, 0, 0));
        left.addView(Ui.button(a, a.getString(R.string.touch_edit), v -> a.editTouch()), Ui.full(0, dp(8), 0, 0));

        LinearLayout pane = pane();
        String pad = TouchOverlay.gamepad();
        pane.addView(Ui.text(a, controls.mode() == TouchControls.ON ? a.getString(R.string.touch_state_on)
                : controls.mode() == TouchControls.OFF ? a.getString(R.string.touch_state_off)
                : pad == null ? a.getString(R.string.touch_auto_none) : a.getString(R.string.touch_auto_pad, pad), 13, DIM, false));
        pane.addView(stepper(a.getString(R.string.touch_size, Math.round(controls.size() * 100)), controls::changeSize), Ui.full(0, dp(6), 0, 0));
        pane.addView(stepper(a.getString(R.string.touch_opacity, controls.opacity()), controls::changeOpacity), Ui.full(0, dp(6), 0, 0));
        pane.addView(Ui.text(a, a.getString(R.string.touch_which), 14, TEXT, true), Ui.full(0, dp(12), 0, 0));
        for (TouchControls.Control k : controls.all) {
            pane.addView(option(a.getString(k.label), k.shown, on -> {
                k.shown = on;
                controls.save(k);
            }));
        }
        pane.addView(option(a.getString(R.string.touch_slots), controls.slots(), controls::setSlots));
        Button reset = Ui.button(a, a.getString(R.string.touch_reset), v -> {
            controls.resetLayout();
            a.show();
        });
        pane.addView(reset, Ui.full(0, dp(8), 0, 0));
        ScrollView scroll = scroll(pane);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> touchScroll = y);
        int at = touchScroll;
        scroll.post(() -> scroll.scrollTo(0, at));
        page.addView(columns(scroll(left), scroll, 1f, 0.8f), fill());
        return page;
    }

    private View option(String label, boolean on, java.util.function.Consumer<Boolean> set) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(44));
        row.addView(Ui.text(a, label, 14, TEXT, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Switch s = toggle(on, (b, now) -> {
            set.accept(now);
            a.show();
        });
        s.setContentDescription(label);
        row.addView(s);
        row.setOnClickListener(v -> s.toggle());
        return row;
    }

    private View stepper(String value, java.util.function.IntConsumer change) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Ui.text(a, value, 14, TEXT, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        for (int by : new int[] {-1, 1}) {
            Button b = Ui.button(a, by < 0 ? "−" : "+", v -> {
                change.accept(by);
                a.show();
            });
            b.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(46), dp(44));
            p.leftMargin = dp(6);
            row.addView(b, p);
        }
        return row;
    }

    /** The layout in small, on a screen of this one's shape. */
    private static final class Preview extends View {
        private final TouchControls controls;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float shape, screenDp;

        Preview(SetupActivity a, TouchControls controls) {
            super(a);
            this.controls = controls;
            android.graphics.Rect r = a.getWindowManager().getCurrentWindowMetrics().getBounds();
            shape = Math.min(r.width(), r.height()) / (float) Math.max(r.width(), r.height());
            screenDp = Math.max(r.width(), r.height()) / a.getResources().getDisplayMetrics().density;
            setContentDescription(a.getString(R.string.touch_edit));
        }

        @Override
        protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            setMeasuredDimension(width, Math.round(width * shape));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            float dp = w / screenDp;
            drawGame(canvas, w, h, paint);
            for (TouchControls.Control k : controls.all) {
                if (!k.shown) continue;
                float r = k.sizeDp * k.scale * controls.size() * dp / 2;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xb01a1222);
                canvas.drawCircle(k.x * w, k.y * h, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1, dp * 2));
                paint.setColor(ACCENT);
                canvas.drawCircle(k.x * w, k.y * h, r, paint);
            }
        }
    }

    /** Where the game's picture is, 16:9 between black bars, with its item slots and the player's bars. */
    private static void drawGame(Canvas canvas, int w, int h, Paint paint) {
        float unit = Math.min(w / 640f, h / 360f), x = w / 2f - 320 * unit, y = h / 2f - 180 * unit;
        canvas.drawColor(0xff000000);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff26313f);
        canvas.drawRect(x, y, x + 640 * unit, y + 360 * unit, paint);
        paint.setColor(0xff4d5661);
        for (int i = 0; i < 8; i++) {
            canvas.drawRect(x + (20 + 20 * i) * unit, y + 21 * unit, x + (38 + 20 * i) * unit, y + 39 * unit, paint);
        }
        int[] bars = {0xff5a8a3a, 0xff9a7038, 0xff3a6a92};
        for (int i = 0; i < 3; i++) {
            paint.setColor(bars[i]);
            canvas.drawRect(x + 558 * unit, y + (20 + 9 * i) * unit, x + 600 * unit, y + (25 + 9 * i) * unit, paint);
        }
    }

    /** The layout editor's background. */
    static View gameBackdrop(Context c) {
        Paint paint = new Paint();
        return new View(c) {
            @Override
            protected void onDraw(Canvas canvas) {
                drawGame(canvas, getWidth(), getHeight(), paint);
            }
        };
    }

    // --- parts

    /** One of TouchIcons' drawings, in the embers' colours or one of its own (not 0). */
    static Drawable icon(Context c, String[] art, int color) {
        int h = art.length, w = art[0].length(), n = Math.max(w, h);
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (art[y].charAt(x) == '#') {
                    b.setPixel(x + (n - w) / 2, y + (n - h) / 2, color != 0 ? color : EMBERS[y * (EMBERS.length - 1) / h]);
                }
            }
        }
        BitmapDrawable d = new BitmapDrawable(c.getResources(), b);
        d.setFilterBitmap(false);
        return d;
    }

    LinearLayout head(int title, View action) {
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(dp(46));
        head.setPadding(0, 0, 0, dp(8));
        head.addView(Ui.text(a, a.getString(title), 19, TEXT, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (action != null) head.addView(action);
        return head;
    }

    private View choice(int current, java.util.function.IntConsumer pick, int... labels) {
        LinearLayout row = new LinearLayout(a);
        for (int i = 0; i < labels.length; i++) {
            int at = i;
            Button b = Ui.button(a, a.getString(labels[i]), v -> pick.accept(at));
            b.setSelected(i == current);
            if (i == current) b.setTextColor(ACCENT);
            else b.setTextColor(DIM);
            b.setBackground(Ui.selectable(a, i == current ? 0xff453b55 : CARD, false));
            row.addView(b, Ui.wrap(i > 0 ? dp(4) : 0, 0, 0, 0));
        }
        return row;
    }

    private Switch toggle(boolean on, CompoundButton.OnCheckedChangeListener l) {
        Switch s = new Switch(a);
        s.setChecked(on);
        s.setMinimumHeight(dp(44));
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[] {ACCENT, 0xffcfc8d8}));
        s.setTrackTintList(new ColorStateList(states, new int[] {0xffa08a5c, 0xff5a5168}));
        CompoundButton.OnCheckedChangeListener once = new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean now) {
                b.setOnCheckedChangeListener(null);  // the listener may set it back
                l.onCheckedChanged(b, now);
                b.setOnCheckedChangeListener(this);
            }
        };
        s.setOnCheckedChangeListener(once);
        return s;
    }

    private EditText field(String value, String hint, int type) {
        EditText e = new EditText(a);
        e.setText(value);
        e.setHint(hint);
        e.setHintTextColor(0xff6f687a);
        e.setTextColor(TEXT);
        e.setTextSize(16);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setPadding(dp(12), dp(9), dp(12), dp(9));
        e.setBackground(Ui.rounded(a, Ui.BG, dp(1), 0xff4b4259));
        return e;
    }

    private View labelled(int label, View field) {
        LinearLayout l = column();
        l.addView(Ui.text(a, a.getString(label), 12, DIM, false));
        l.addView(field, Ui.full(0, dp(3), 0, 0));
        return l;
    }

    private void confirm(String title, String text, int go, Runnable action) {
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setMessage(text)
                .setPositiveButton(go, (d, w) -> action.run()).setNegativeButton(R.string.cancel, null).show();
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout pane() {
        LinearLayout l = column();
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        l.setBackground(Ui.rounded(a, CARD, 0, 0));
        return l;
    }

    private ScrollView scroll(View inside) {
        ScrollView s = new ScrollView(a);
        s.setVerticalScrollBarEnabled(false);
        s.addView(inside);
        return s;
    }

    private View columns(View left, View right, float leftShare, float rightShare) {
        LinearLayout l = new LinearLayout(a);
        l.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, leftShare));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, rightShare);
        p.leftMargin = dp(14);
        l.addView(right, p);
        l.setPadding(0, 0, 0, dp(10));
        return l;
    }

    private View equal(View... vs) {
        LinearLayout l = new LinearLayout(a);
        for (int i = 0; i < vs.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) p.leftMargin = dp(6);
            l.addView(vs[i], p);
        }
        return l;
    }

    private Button small(int label, View.OnClickListener l) {
        Button b = Ui.button(a, a.getString(label), l);
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setSingleLine(true);
        return b;
    }

    static void enable(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1 : 0.4f);
    }

    private static LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
    }

    private int dp(int v) {
        return Ui.dp(a, v);
    }
}
