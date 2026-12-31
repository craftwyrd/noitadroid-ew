package io.github.zhouwuqi.noitadroid;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The launcher's side of ProxyService: the room as it is now, asked for twice a second while the launcher shows. */
final class Proxy implements ServiceConnection {
    /** nativeStatus's lines (tools/android/proxy/overlay/session.rs). */
    static final class Status {
        static final class Player {
            final String role, name;  // role: host, me or other

            Player(String role, String name) {
                this.role = role;
                this.name = name;
            }
        }

        private String state = "idle";
        String error;  // why the last room ended; empty: the host left or kicked us
        boolean ready, game;  // the game may start; it's connected
        final List<Player> players = new ArrayList<>();

        Status(String text) {
            for (String line : text.split("\n")) {
                int eq = line.indexOf('=');
                if (eq < 0) continue;
                String v = line.substring(eq + 1);
                switch (line.substring(0, eq)) {
                    case "state": state = v; break;
                    case "error": error = v; break;
                    case "ready": ready = v.equals("1"); break;
                    case "game": game = v.equals("1"); break;
                    case "player":
                        int space = v.indexOf(' ');
                        if (space > 0) players.add(new Player(v.substring(0, space), v.substring(space + 1)));
                        break;
                    default:
                }
            }
        }

        boolean idle() {
            return state.equals("idle");
        }

        boolean inRoom() {
            return state.equals("room");
        }
    }

    private static final long EVERY = 500;

    private final Context c;
    private final Runnable changed;
    private final Handler handler = new Handler(Looper.getMainLooper(), this::handle);
    private final Messenger answers = new Messenger(handler);
    private final Runnable ask = this::ask;
    private Messenger service;
    private boolean bound, joining;
    private String last = "";
    private Consumer<String> prepared;
    private Status status = new Status("");

    Proxy(Context c, Runnable changed) {
        this.c = c;
        this.changed = changed;
    }

    /** Whether the app was built with the proxy. */
    static boolean available(Context c) {
        return new File(c.getApplicationInfo().nativeLibraryDir, "libewproxy.so").exists();
    }

    Status status() {
        return status;
    }

    void bind() {
        if (!bound && available(c)) bound = c.bindService(new Intent(c, ProxyService.class), this, Context.BIND_AUTO_CREATE);
    }

    void unbind() {
        if (!bound) return;
        bound = false;
        joining = false;  // by the next answer the service has got it, and the room may have ended meanwhile
        service = null;
        prepared = null;
        handler.removeCallbacksAndMessages(null);
        c.unbindService(this);
    }

    void join() {
        c.startForegroundService(new Intent(c, ProxyService.class).putExtra("name", Online.name(c))
                .putExtra("address", Online.address(c)).putExtra("host", Online.host(c))
                .putExtra("game", GameCheck.gameDir(c).getPath()).putExtra("lang", Lang.get(c)));
        joining = true;
        update("state=connecting");
    }

    void leave() {
        send(ProxyService.LEAVE);
    }

    /** Puts the save of this room's run in place; then gets "new", "continue", or "!" and what went wrong. */
    void prepare(Consumer<String> then) {
        prepared = then;
        if (!send(ProxyService.PREPARE)) {
            prepared = null;
            then.accept("!" + ProxyService.class.getSimpleName());
        }
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder binder) {
        service = new Messenger(binder);
        ask();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {  // it crashed; Android starts and binds it again
        service = null;
        handler.removeCallbacks(ask);
        update("state=idle\nerror=" + ProxyService.class.getSimpleName());
        if (prepared != null) {
            Consumer<String> p = prepared;
            prepared = null;
            p.accept("!" + ProxyService.class.getSimpleName());
        }
    }

    private void ask() {
        handler.removeCallbacks(ask);
        send(ProxyService.STATUS);
        handler.postDelayed(ask, EVERY);
    }

    private boolean send(int what) {
        if (service == null) return false;
        Message m = Message.obtain(null, what);
        m.replyTo = answers;
        try {
            service.send(m);
            return true;
        } catch (RemoteException e) {
            return false;
        }
    }

    private boolean handle(Message m) {
        String text = m.getData().getString("text", "");
        if (m.what == ProxyService.PREPARE) {
            Consumer<String> p = prepared;
            prepared = null;
            if (p != null) p.accept(text);
        } else {
            update(text);
        }
        return true;
    }

    private void update(String text) {
        Status s = new Status(text);
        // An answer from before the service got to the request to join.
        if (joining && s.idle() && s.error == null) return;
        if (!text.equals("state=connecting")) joining = false;
        if (text.equals(last)) return;
        last = text;
        status = s;
        changed.run();
    }
}
