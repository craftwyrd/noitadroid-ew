package io.github.zhouwuqi.noitadroid;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The mods in the game's mods folder, and which are on, in what order: the game's own save00/mod_config.xml, which it
 * reads when it starts, so this only writes while it isn't running. Entries for mods that aren't in the folder (the
 * Workshop's, in a save from a PC) stay as they are.
 *
 * A mod's DLLs only load when the APK has them recompiled, and exactly those (runtime/moddll.c): the build script
 * lists them in noitadroid.properties, and a mod with any other DLL can't be turned on here. An app that builds the
 * game's code on the device has them only once it was built with the online mod there (NativeBuild.hasOnline).
 */
final class ModStore {
    static final String ONLINE = "quant.ew";  // on with the Multiplayer page's switch, not its own

    private static final Pattern ENTRY = Pattern.compile("<Mod\\b([^>]*)>");
    private static final File CONFIG = new File(SaveTransfer.SAVES, "save00/mod_config.xml");
    private static final File SHARED = new File(SaveTransfer.SAVES, "save_shared/config.xml");

    static final class Mod {
        String dir, name, description;
        boolean enabled;
        boolean fullAccess;  // asks for the whole Lua API: files, programs
        int dlls;
        final List<String> unsupported = new ArrayList<>();  // DLLs this APK doesn't have
        private String attributes;  // its entry, when it has one
        private boolean elsewhere;  // not in the mods folder
    }

    private final File folder;
    private final Set<String> built;  // null when the APK doesn't say
    final String onlineBuilt;  // the version of the online mod the APK was built from, or null
    final boolean needsBuild;  // the game's code was built without the online mod's DLLs
    private final List<Mod> all = new ArrayList<>();

    ModStore(Context c) {
        folder = new File(GameCheck.gameDir(c), "mods");
        Properties p = NativeBuild.properties(c);
        built = builtDlls(p);
        needsBuild = !NativeBuild.hasOnline(c, p);
        onlineBuilt = p.getProperty("ew.version");
        String config = read(CONFIG);
        Set<String> listed = new HashSet<>();
        for (Matcher m = ENTRY.matcher(config); m.find(); ) {
            Mod mod = new Mod();
            mod.attributes = m.group(1);
            mod.dir = unescape(attribute(mod.attributes, "name", ""));
            mod.enabled = attribute(mod.attributes, "enabled", "0").equals("1");
            boolean local = attribute(mod.attributes, "workshop_item_id", "0").equals("0");
            mod.elsewhere = !local || !isMod(mod.dir) || !listed.add(mod.dir);
            if (!mod.elsewhere) describe(mod);
            all.add(mod);
        }
        File[] dirs = folder.listFiles();
        if (dirs == null) return;
        java.util.Arrays.sort(dirs);
        for (File d : dirs) {
            if (d.getName().startsWith(".") || listed.contains(d.getName()) || !isMod(d.getName())) continue;
            Mod mod = new Mod();
            mod.dir = d.getName();
            describe(mod);
            all.add(mod);
        }
    }

    private boolean isMod(String dir) {
        return !dir.isEmpty() && !dir.contains("/") && !dir.startsWith(".") && new File(new File(folder, dir), "mod.xml").isFile();
    }

    /** Those in the mods folder, in the game's order. */
    List<Mod> mods() {
        List<Mod> here = new ArrayList<>();
        for (Mod m : all) if (!m.elsewhere) here.add(m);
        return here;
    }

    Mod online() {
        for (Mod m : mods()) if (m.dir.equals(ONLINE)) return m;
        return null;
    }

    /** The online mod is there, with the DLLs this app plays. */
    boolean onlineFits() {
        Mod m = online();
        return m != null && m.dlls > 0 && m.unsupported.isEmpty();
    }

    /** The version of the online mod in the folder, or null. */
    String onlineVersion() {
        Matcher m = Pattern.compile("return\\s*\"([^\"]+)\"").matcher(read(new File(folder, ONLINE + "/files/version.lua")));
        return m.find() ? m.group(1) : null;
    }

    /** One place up (-1) or down (1) among those in the folder. */
    void move(Mod m, int by) throws IOException {
        List<Mod> here = mods();
        int to = here.indexOf(m) + by;
        if (to < 0 || to >= here.size()) return;
        int a = all.indexOf(m), b = all.indexOf(here.get(to));
        all.set(a, here.get(to));
        all.set(b, m);
        save();
    }

    void setEnabled(Mod m, boolean on) throws IOException {
        m.enabled = on;
        save();
    }

    void delete(Mod m) throws IOException {
        NativeBuild.delete(new File(folder, m.dir));
        if (new File(folder, m.dir).exists()) throw new IOException(m.dir);
        all.remove(m);
        save();
    }

    /** Before the game starts: the online mod on or off, and the game's sandbox off when a mod that's on needs that. */
    void prepare(boolean online) throws IOException {
        Mod ew = online();
        if (ew != null && ew.enabled != online) setEnabled(ew, online);
        for (Mod m : mods()) {
            if (m.enabled && m.fullAccess) {
                setShared("mods_sandbox_enabled", "0");
                return;
            }
        }
    }

    private void save() throws IOException {
        StringBuilder sb = new StringBuilder("<Mods>\n");
        for (Mod m : all) {
            String attrs = m.attributes != null ? m.attributes.replaceAll("/\\s*$", "")
                    : " enabled=\"0\" name=\"" + escape(m.dir) + "\" settings_fold_open=\"0\" workshop_item_id=\"0\" ";
            sb.append("  <Mod").append(withAttribute(attrs, "enabled", m.enabled ? "1" : "0")).append("></Mod>\n");
        }
        write(CONFIG, sb.append("</Mods>\n").toString());
    }

    private static void setShared(String key, String value) throws IOException {
        String xml = read(SHARED);
        Matcher m = Pattern.compile("<Config\\b([^>]*)>").matcher(xml);
        if (!m.find()) {  // the game hasn't started yet: it fills in the rest (as runtime/android_main.c's own does)
            write(SHARED, "<Config\n " + key + "=\"" + value + "\"\n>\n</Config>\n");
        } else if (!value.equals(attribute(m.group(1), key, null))) {
            write(SHARED, xml.substring(0, m.start(1)) + withAttribute(m.group(1), key, value) + xml.substring(m.end(1)));
        }
    }

    // --- a mod's folder

    private void describe(Mod m) {
        File dir = new File(folder, m.dir);
        String xml = read(new File(dir, "mod.xml")).replaceAll("(?s)<!--.*?-->", "");
        Matcher tag = Pattern.compile("(?s)<Mod\\b(.*)").matcher(xml);
        String attrs = tag.find() ? tag.group(1) : "";
        m.name = unescape(attribute(attrs, "name", m.dir));
        m.description = unescape(attribute(attrs, "description", "")).replace("\\n", "\n");
        m.fullAccess = attribute(attrs, "request_no_api_restrictions", "0").equals("1");
        findDlls(dir, m);
    }

    private void findDlls(File dir, Mod m) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                findDlls(f, m);
            } else if (f.getName().toLowerCase(Locale.ROOT).endsWith(".dll")) {
                m.dlls++;
                // The online mod's page says when only the build is missing.
                boolean has = built == null || built.contains(identity(f)) && (!needsBuild || m.dir.equals(ONLINE));
                if (!has) m.unsupported.add(f.getName());
            }
        }
    }

    /** "mod.dlls": name:entry:size:stamp of each, in hex, separated by commas. */
    private static Set<String> builtDlls(Properties p) {
        String s = p.getProperty("mod.dlls");
        return s == null ? null : new HashSet<>(java.util.Arrays.asList(s.toLowerCase(Locale.ROOT).split(",")));
    }

    /** What runtime/moddll.c compares, from the file's PE header. */
    private static String identity(File f) {
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[(int) Math.min(4096, in.length())];
            in.readFully(b);
            ByteBuffer h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
            int nt = h.getInt(0x3c);
            return String.format(Locale.ROOT, "%s:%x:%x:%x", f.getName().toLowerCase(Locale.ROOT), h.getInt(nt + 40),
                    h.getInt(nt + 80), h.getInt(nt + 8));
        } catch (IOException | IndexOutOfBoundsException e) {
            return "";
        }
    }

    // --- a mod from a zip

    /** A mod unpacked next to the others, not among them yet. */
    static final class Import {
        String dir;
        boolean replaces;
        private File from;
    }

    /**
     * Unpacks the mod in a zip: the folder with mod.xml in it, or the zip's top, which then is named after the zip. A
     * branch's name, which GitHub adds to the folder, goes: mods refer to their own files by the folder's name.
     */
    Import unpack(InputStream zipped, String zipName) throws IOException {
        File work = new File(folder, ".import");
        NativeBuild.delete(work);
        if (!work.mkdirs()) throw new IOException("can't create " + work);
        String top = work.getCanonicalPath() + File.separator;
        byte[] buf = new byte[1 << 16];
        String root = null;  // the shallowest folder with a mod.xml, "" or "a/b/"
        try (ZipInputStream in = new ZipInputStream(zipped)) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                String name = e.getName().replace('\\', '/');
                File out = new File(work, name);
                if (!out.getCanonicalPath().startsWith(top)) {
                    if (e.isDirectory()) continue;
                    throw new IOException("bad path: " + name);
                }
                if (e.isDirectory() || name.endsWith("/")) {
                    out.mkdirs();
                    continue;
                }
                out.getParentFile().mkdirs();
                try (OutputStream o = new FileOutputStream(out)) {
                    for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                }
                if (name.equals("mod.xml") || name.endsWith("/mod.xml")) {
                    String at = name.substring(0, name.length() - "mod.xml".length());
                    if (root == null || at.length() < root.length()) root = at;
                }
            }
        } catch (IOException | RuntimeException e) {
            NativeBuild.delete(work);
            throw e;
        }
        if (root == null) {
            NativeBuild.delete(work);
            return null;
        }
        Import i = new Import();
        i.from = new File(work, root);
        String dir = root.isEmpty() ? zipName.replaceAll("(?i)\\.zip$", "") : i.from.getName();
        i.dir = dir.replaceAll("-(main|master)$", "").replaceAll("[/\\\\:*?\"<>|]", "_").replaceAll("^\\.+", "");
        if (i.dir.isEmpty()) i.dir = "mod";
        i.replaces = new File(folder, i.dir).exists();
        return i;
    }

    void finish(Import i) throws IOException {
        File to = new File(folder, i.dir);
        try {
            NativeBuild.delete(to);
            if (!i.from.renameTo(to)) throw new IOException("can't create " + to);
        } finally {
            cancelImport();
        }
    }

    void cancelImport() {
        NativeBuild.delete(new File(folder, ".import"));
    }

    // --- the game's XML, which isn't always XML: only attributes matter here

    private static String attribute(String attrs, String key, String missing) {
        Matcher m = Pattern.compile("(?:^|\\s)" + key + "\\s*=\\s*\"([^\"]*)\"").matcher(attrs);
        return m.find() ? m.group(1) : missing;
    }

    private static String withAttribute(String attrs, String key, String value) {
        Matcher m = Pattern.compile("(?:^|\\s)" + key + "\\s*=\\s*\"([^\"]*)\"").matcher(attrs);
        if (m.find()) return attrs.substring(0, m.start(1)) + value + attrs.substring(m.end(1));
        return " " + key + "=\"" + value + "\"" + attrs;
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String unescape(String s) {
        return s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }

    private static String read(File f) {
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            if (f.exists()) Log.w("noitadroid", "can't read " + f + ": " + e);
            return "";
        }
    }

    private static void write(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        File part = new File(f.getPath() + ".part");
        NativeBuild.write(part, s);
        Files.move(part.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
