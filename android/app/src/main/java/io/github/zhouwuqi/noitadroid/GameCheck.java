package io.github.zhouwuqi.noitadroid;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaScannerConnection;
import android.os.Environment;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * What the game needs before it can start, checked the way runtime/android_main.c and runtime/main.c will use it:
 * all-files access to shared storage, the game files in /sdcard/noitadroid/Noita, the build of the game this APK
 * is for, and (when the app builds it on the device: NativeBuild) the game's native code. The APK's build script
 * writes the game build's facts into it (assets/noitadroid.properties: the sha256 of noita.exe and msvcp120.dll,
 * data.wak's size, FMOD's version).
 *
 * The game is Steam's, which has no offline installer: the user copies the game folder over. (GOG's installer, which
 * the app could unpack, holds another build of noita.exe.)
 */
final class GameCheck {
    enum State { OK, MISSING, WRONG, WAITING, INFO }

    static final String STEAM_BUILD = "17130612";
    static final String[] REQUIRED = {"noita.exe", "msvcp120.dll", "data/data.wak"};

    final State access, files, version, sound, nativeCode;
    final File home = home();
    final File gameDir;
    final List<String> missing = new ArrayList<>();
    long wakSize = -1, wakExpected = -1;
    String wrongFile, wrongHash;
    final String fmodVersion;
    /** FMOD's libraries are in the APK; else, whether the app can import the user's own. */
    final boolean fmodBundled, fmodImports;
    /** FMOD's Android download, when there's no FMOD yet and there is one. */
    File fmodArchive;
    /** When the app builds the game's code on the device: why it has to, or NONE. */
    NativeBuild.Need need = NativeBuild.Need.NONE;
    final boolean buildsOnDevice;

    static File home() {
        return new File(Environment.getExternalStorageDirectory(), "noitadroid-steam");
    }

    /** The game folder: <home>/Noita, or the one the user chose (a copy on a memory card, say). */
    static File gameDir(Context c) {
        String chosen = c.getSharedPreferences("game", Context.MODE_PRIVATE).getString("dir", null);
        return chosen != null ? new File(chosen) : new File(home(), "Noita");
    }

    /** Another game folder, or back to <home>/Noita (null). */
    static void setGameDir(Context c, File dir) {
        SharedPreferences.Editor e = c.getSharedPreferences("game", Context.MODE_PRIVATE).edit();
        (dir == null ? e.remove("dir") : e.putString("dir", dir.getPath())).apply();
    }

    /**
     * .nomedia in <home>, and in the game folder the user chose, so the phone's gallery leaves the game's and the
     * mods' pictures out. Not in Download or a storage's top folder: that would hide the user's own.
     */
    void hideFromGallery(Context c) {
        if (access != State.OK) return;
        home.mkdirs();
        noMedia(c, home);
        File top = Environment.getExternalStorageDirectory();
        if (files == State.OK && !gameDir.toPath().startsWith(home.toPath()) && !gameDir.equals(top)
                && !gameDir.equals(new File(top, Environment.DIRECTORY_DOWNLOADS))
                && !new File("/storage").equals(gameDir.getParentFile())) {
            noMedia(c, gameDir);
        }
    }

    private static void noMedia(Context c, File dir) {
        try {
            if (new File(dir, ".nomedia").createNewFile()) {  // new: a scan drops the pictures already listed
                MediaScannerConnection.scanFile(c.getApplicationContext(), new String[] {dir.getPath()}, null, null);
            }
        } catch (IOException e) {
            android.util.Log.w("noitadroid", dir + "/.nomedia", e);
        }
    }

    GameCheck(Context context) {
        Properties build = NativeBuild.properties(context);
        buildsOnDevice = NativeBuild.onDevice(build);
        gameDir = gameDir(context);
        fmodBundled = new File(context.getApplicationInfo().nativeLibraryDir, "libfmodstudio.so").exists();
        fmodImports = FmodImport.supported(build);
        String imported = FmodImport.version(context);  // the user's own FMOD, imported into the app
        fmodVersion = fmodBundled ? build.getProperty("fmod", "") : imported != null ? imported : "";
        sound = fmodBundled || imported != null ? State.OK : State.INFO;

        access = Environment.isExternalStorageManager() ? State.OK : State.MISSING;
        if (access != State.OK) {
            files = version = State.WAITING;
            nativeCode = buildsOnDevice ? State.WAITING : State.OK;
            return;
        }
        if (sound != State.OK) fmodArchive = FmodImport.findArchive();
        for (String name : REQUIRED) {
            if (!new File(gameDir, name).isFile()) missing.add(name);
        }
        wakExpected = Long.parseLong(build.getProperty("data.wak.size", "-1"));
        wakSize = new File(gameDir, "data/data.wak").length();
        if (!missing.isEmpty()) {
            files = State.MISSING;
        } else if (wakExpected >= 0 && wakSize != wakExpected) {
            files = State.WRONG;  // copied in part (or another build)
        } else {
            files = State.OK;
        }
        if (!missing.contains("noita.exe") && !missing.contains("msvcp120.dll")) {
            SharedPreferences cache = context.getSharedPreferences("hashes", Context.MODE_PRIVATE);
            for (String name : new String[] {"noita.exe", "msvcp120.dll"}) {
                String want = build.getProperty(name + ".sha256");
                String have = sha256(new File(gameDir, name), cache);
                if (want != null && !want.equalsIgnoreCase(have)) {
                    wrongFile = name;
                    wrongHash = have;
                    break;
                }
            }
            version = wrongFile == null ? State.OK : State.WRONG;
        } else {
            version = State.WAITING;
        }
        if (!buildsOnDevice) {
            nativeCode = State.OK;  // in the APK
        } else if (files != State.OK || version != State.OK) {
            nativeCode = State.WAITING;
        } else {
            need = NativeBuild.need(context, build);
            nativeCode = need == NativeBuild.Need.NONE ? State.OK : State.MISSING;
        }
    }

    /**
     * This app can import FMOD but hasn't yet, so the game would be silent.
     */
    static boolean canAddSound(Context c) {
        return FmodImport.supported(NativeBuild.properties(c)) && FmodImport.version(c) == null
                && !new File(c.getApplicationInfo().nativeLibraryDir, "libfmodstudio.so").exists();
    }

    /** Everything the game needs; sound is optional. */
    boolean ready() {
        return access == State.OK && files == State.OK && version == State.OK && nativeCode == State.OK;
    }

    /** noita.exe is 15 MB: its hash is kept for the file's size and time, so later starts don't read it again. */
    private static String sha256(File file, SharedPreferences cache) {
        String key = file.getPath() + ":" + file.length() + ":" + file.lastModified();
        String hex = cache.getString(key, null);
        if (hex != null) return hex;
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 20];
            for (int n; (n = in.read(buf)) > 0; ) digest.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest.digest()) sb.append(String.format("%02x", b));
            hex = sb.toString();
        } catch (IOException | NoSuchAlgorithmException e) {
            return "";
        }
        cache.edit().putString(key, hex).apply();
        return hex;
    }
}
