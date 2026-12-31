package io.github.zhouwuqi.noitadroid;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.List;

/**
 * The launcher's Multiplayer page: whether the next start plays Noita Entangled Worlds, the player's name and the
 * room's address. The room itself is the proxy's (ProxyService), which the game finds at a port of this device.
 */
final class Online {
    static final String DEFAULT_PORT = "5123";
    static final int GAME_PORT = 21251;

    private Online() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("online", Context.MODE_PRIVATE);
    }

    static boolean isOn(Context c) {
        return prefs(c).getBoolean("on", false);
    }

    static void setOn(Context c, boolean on) {
        prefs(c).edit().putBoolean("on", on).apply();
    }

    static String name(Context c) {
        return prefs(c).getString("name", "");
    }

    static String host(Context c) {
        return prefs(c).getString("room_host", "");
    }

    static String port(Context c) {
        return prefs(c).getString("room_port", DEFAULT_PORT);
    }

    static void set(Context c, String name, String host, String port) {
        prefs(c).edit().putString("name", name.trim()).putString("room_host", host.trim())
                .putString("room_port", port.trim()).apply();
    }

    /** What's wrong with the entries, as a string's id, or 0. */
    static int problem(Context c) {
        if (name(c).isEmpty()) return R.string.net_bad_name;
        if (host(c).isEmpty() || host(c).matches(".*[\\s/].*")) return R.string.net_bad_address;
        boolean port = port(c).matches("[1-9]\\d{0,4}") && Integer.parseInt(port(c)) <= 65535;
        return port ? 0 : R.string.net_bad_port;
    }

    /** For the proxy: an IP address or a name, and the port. */
    static String address(Context c) {
        String host = host(c);
        boolean v6 = host.indexOf(':') >= 0 && !host.startsWith("[");
        return (v6 ? "[" + host + "]" : host) + ":" + port(c);
    }

    /** What the game reads at its start. */
    static List<String> env(Context c) {
        return isOn(c) ? Collections.singletonList("NP_NOITA_ADDR=127.0.0.1:" + GAME_PORT) : Collections.emptyList();
    }
}
