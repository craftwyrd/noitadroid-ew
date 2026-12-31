package io.github.zhouwuqi.noitadroid;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The releases of the online mod (quant.ew) on GitHub: the newest one's version, and the mod of a given one. Its DLLs
 * are recompiled into the APK, so the app installs only the version it was built from; a newer one needs a newer app.
 */
final class ModUpdate {
    private static final String RELEASES = "https://github.com/craftwyrd/noita_entangled_worlds/releases";

    private ModUpdate() {
    }

    /** From where releases/latest redirects to: GitHub's API would limit how often an address may ask. */
    static String latest() throws IOException {
        HttpURLConnection c = open(RELEASES + "/latest");
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod("HEAD");
        try {
            int code = c.getResponseCode();
            String to = c.getHeaderField("Location");
            Matcher m = Pattern.compile("/tag/v(\\d+\\.\\d+\\.\\d+)$").matcher(to == null ? "" : to);
            if (!m.find()) throw new IOException("HTTP " + code);
            return m.group(1);
        } finally {
            c.disconnect();
        }
    }

    /** The zip of the mod's folder. */
    static InputStream download(String version) throws IOException {
        HttpURLConnection c = open(RELEASES + "/download/v" + version + "/" + ModStore.ONLINE + ".zip");
        int code = c.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        return c.getInputStream();
    }

    /** Whether version a is newer than b, both as 1.2.3. */
    static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.min(x.length, y.length); i++) {
            int d = Integer.compare(Integer.parseInt(x[i]), Integer.parseInt(y[i]));
            if (d != 0) return d > 0;
        }
        return x.length > y.length;
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "noitadroid");
        return c;
    }
}
