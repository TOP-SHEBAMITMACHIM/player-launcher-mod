package com.hidecalc;

import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Hidden files live inside the launcher's private storage (files/vault or files/vault_decoy),
 * where no other app, file manager or computer can see them. Hiding moves a file in; restoring
 * moves it back to where it came from (remembered in a small index file).
 */
final class VaultFiles {
    static final String INDEX = ".hc_index";

    private VaultFiles() {}

    interface Progress { void onProgress(int done, int total, String name); }

    static File root(Context c, boolean decoy) {
        File r = new File(c.getApplicationContext().getFilesDir(), decoy ? "vault_decoy" : "vault");
        if (!r.exists()) r.mkdirs();
        return r;
    }

    static boolean hasStorageAccess() {
        try {
            return Environment.isExternalStorageManager();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Roots of shared storage: internal storage plus any SD card. */
    static List<File> storageRoots(Context c) {
        List<File> out = new ArrayList<>();
        out.add(Environment.getExternalStorageDirectory());
        try {
            for (File f : c.getExternalFilesDirs(null)) {
                if (f == null) continue;
                String p = f.getAbsolutePath();
                int i = p.indexOf("/Android/data/");
                if (i <= 0) continue;
                File r = new File(p.substring(0, i));
                if (!r.equals(Environment.getExternalStorageDirectory()) && !out.contains(r)) out.add(r);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    // ------------------------------------------------------------------ listing

    static List<File> list(File dir) {
        File[] fs = dir.listFiles();
        List<File> l = new ArrayList<>();
        if (fs == null) return l;
        for (File f : fs) if (!f.getName().equals(INDEX)) l.add(f);
        return l;
    }

    static long size(File f) {
        if (f.isFile()) return f.length();
        long s = 0;
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) s += size(c);
        return s;
    }

    static int count(File f) {
        if (f.isFile()) return 1;
        int n = 0;
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) n += count(c);
        return n;
    }

    // ------------------------------------------------------------------ index (original locations)

    private static Properties index(File root) {
        Properties p = new Properties();
        File f = new File(root, INDEX);
        if (f.exists()) {
            try (InputStream in = new FileInputStream(f)) {
                p.load(in);
            } catch (IOException ignored) {
            }
        }
        return p;
    }

    private static void saveIndex(File root, Properties p) {
        try (OutputStream out = new FileOutputStream(new File(root, INDEX))) {
            p.store(out, null);
        } catch (IOException ignored) {
        }
    }

    static String rel(File root, File f) {
        String r = root.getAbsolutePath();
        String a = f.getAbsolutePath();
        return a.length() <= r.length() ? "" : a.substring(r.length() + 1);
    }

    /** Where this item came from, or null if it was created inside the vault. */
    static String originalPath(File root, File item) {
        Properties p = index(root);
        String rel = rel(root, item);
        String tail = "";
        while (!rel.isEmpty()) {
            String orig = p.getProperty(rel);
            if (orig != null) return orig + tail;
            int i = rel.lastIndexOf('/');
            String name = rel.substring(i + 1);
            tail = "/" + name + tail;
            rel = i < 0 ? "" : rel.substring(0, i);
        }
        return null;
    }

    private static void rekey(File root, File from, File to) {
        Properties p = index(root);
        String a = rel(root, from);
        String b = rel(root, to);
        List<String> keys = new ArrayList<>(p.stringPropertyNames());
        boolean changed = false;
        for (String k : keys) {
            if (k.equals(a) || k.startsWith(a + "/")) {
                String v = p.getProperty(k);
                p.remove(k);
                p.setProperty(b + k.substring(a.length()), v);
                changed = true;
            }
        }
        if (changed) saveIndex(root, p);
    }

    private static void unkey(File root, File item) {
        Properties p = index(root);
        String a = rel(root, item);
        boolean changed = false;
        for (String k : new ArrayList<>(p.stringPropertyNames())) {
            if (k.equals(a) || k.startsWith(a + "/")) {
                p.remove(k);
                changed = true;
            }
        }
        if (changed) saveIndex(root, p);
    }

    // ------------------------------------------------------------------ operations

    /** Moves outside files/folders into the vault folder dest. Returns how many items failed. */
    static int hide(Context c, File root, List<File> sources, File dest, Progress progress) {
        int total = 0;
        for (File s : sources) total += count(s);
        int[] done = {0};
        int failed = 0;
        Properties p = index(root);
        List<String> scan = new ArrayList<>();
        for (File s : sources) {
            File target = unique(dest, s.getName());
            collectPaths(s, scan);
            if (move(s, target, done, total, progress)) {
                p.setProperty(rel(root, target), s.getAbsolutePath());
            } else {
                failed++;
            }
        }
        saveIndex(root, p);
        scan(c, scan); // removes them from the gallery / music apps
        return failed;
    }

    /** Moves an item back to its original place (or to Download/מהכספת). Returns the new location. */
    static File restore(Context c, File root, File item, Progress progress) {
        String orig = originalPath(root, item);
        File target;
        if (orig != null) {
            File o = new File(orig);
            File parent = o.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            target = o.exists() ? unique(parent, o.getName()) : o;
        } else {
            File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "מהכספת");
            d.mkdirs();
            target = unique(d, item.getName());
        }
        int[] done = {0};
        if (!move(item, target, done, count(item), progress)) return null;
        unkey(root, item);
        List<String> scan = new ArrayList<>();
        collectPaths(target, scan);
        scan(c, scan);
        return target;
    }

    static boolean moveInside(File root, File item, File destDir) {
        File target = unique(destDir, item.getName());
        if (destDir.getAbsolutePath().startsWith(item.getAbsolutePath() + "/")) return false; // into itself
        if (!item.renameTo(target)) return false;
        rekey(root, item, target);
        return true;
    }

    static boolean rename(File root, File item, String newName) {
        if (newName.isEmpty() || newName.contains("/") || newName.equals(INDEX)) return false;
        File target = new File(item.getParentFile(), newName);
        if (target.exists()) return false;
        if (!item.renameTo(target)) return false;
        rekey(root, item, target);
        return true;
    }

    static void delete(File root, File item) {
        unkey(root, item);
        deleteRecursive(item);
    }

    static File newFolder(File dir, String name) {
        File f = unique(dir, name);
        return f.mkdirs() ? f : null;
    }

    // ------------------------------------------------------------------ helpers

    static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 2; ; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
    }

    private static boolean move(File src, File dst, int[] done, int total, Progress progress) {
        if (src.renameTo(dst)) {
            done[0] += count(dst);
            if (progress != null) progress.onProgress(done[0], total, dst.getName());
            return true;
        }
        if (!copy(src, dst, done, total, progress)) {
            deleteRecursive(dst);
            return false;
        }
        deleteRecursive(src);
        return true;
    }

    private static boolean copy(File src, File dst, int[] done, int total, Progress progress) {
        if (src.isDirectory()) {
            if (!dst.mkdirs() && !dst.isDirectory()) return false;
            File[] fs = src.listFiles();
            if (fs != null) {
                for (File f : fs) if (!copy(f, new File(dst, f.getName()), done, total, progress)) return false;
            }
            return true;
        }
        byte[] buf = new byte[256 * 1024];
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (IOException e) {
            return false;
        }
        dst.setLastModified(src.lastModified());
        done[0]++;
        if (progress != null) progress.onProgress(done[0], total, src.getName());
        return true;
    }

    static void deleteRecursive(File f) {
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) deleteRecursive(c);
        f.delete();
    }

    private static void collectPaths(File f, List<String> out) {
        if (f.isDirectory()) {
            File[] fs = f.listFiles();
            if (fs != null) for (File c : fs) collectPaths(c, out);
        } else {
            out.add(f.getAbsolutePath());
        }
    }

    private static void scan(Context c, List<String> paths) {
        if (paths.isEmpty()) return;
        try {
            MediaScannerConnection.scanFile(c.getApplicationContext(), paths.toArray(new String[0]), null, null);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ types & formatting

    static String ext(File f) {
        String n = f.getName();
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    static String kind(File f) {
        if (f.isDirectory()) return "dir";
        switch (ext(f)) {
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "bmp": case "heic": case "heif":
                return "image";
            case "mp4": case "mkv": case "avi": case "mov": case "3gp": case "webm": case "m4v": case "wmv":
                return "video";
            case "mp3": case "m4a": case "aac": case "wav": case "ogg": case "flac": case "opus": case "amr": case "wma":
                return "audio";
            case "pdf":
                return "pdf";
            case "txt": case "log": case "md": case "json": case "xml": case "csv": case "srt": case "lrc": case "ini":
                return "text";
            case "zip": case "rar": case "7z": case "tar": case "gz":
                return "archive";
            case "apk":
                return "apk";
            case "doc": case "docx": case "xls": case "xlsx": case "ppt": case "pptx": case "odt": case "rtf": case "epub":
                return "doc";
            default:
                return "other";
        }
    }

    static String emoji(String kind) {
        switch (kind) {
            case "dir": return "📁";
            case "image": return "🖼️";
            case "video": return "🎬";
            case "audio": return "🎵";
            case "pdf": return "📕";
            case "text": return "📝";
            case "archive": return "🗜️";
            case "apk": return "🤖";
            case "doc": return "📄";
            default: return "📎";
        }
    }

    static String mime(File f) {
        String m = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(f));
        return m == null ? "*/*" : m;
    }

    /** Size like "32 KB", isolated as left-to-right so it reads correctly inside Hebrew text. */
    static String human(long b) {
        return "⁦" + humanRaw(b) + "⁩";
    }

    private static String humanRaw(long b) {
        if (b < 1024) return b + " B";
        double k = b / 1024.0;
        if (k < 1024) return String.format(Locale.US, "%.0f KB", k);
        double m = k / 1024.0;
        if (m < 1024) return String.format(Locale.US, m < 10 ? "%.1f MB" : "%.0f MB", m);
        return String.format(Locale.US, "%.2f GB", m / 1024.0);
    }

    static String date(long t) {
        return new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(new java.util.Date(t));
    }

    /** content:// link that another app (video player, PDF reader) may read once. */
    static Uri shareUri(Context c, File f) {
        try {
            Class<?> fp = Class.forName("androidx.core.content.FileProvider");
            return (Uri) fp.getMethod("getUriForFile", Context.class, String.class, File.class)
                    .invoke(null, c, c.getPackageName() + ".hidecalc.files", f);
        } catch (Throwable t) {
            return null;
        }
    }

    static Intent openWith(Context c, File f) {
        Uri u = shareUri(c, f);
        if (u == null) return null;
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(u, mime(f))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        return Intent.createChooser(i, "פתיחה עם").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static void sortFolderFirst(List<File> l, final String by, final boolean desc) {
        final java.text.Collator col = java.text.Collator.getInstance();
        Collections.sort(l, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            int r;
            switch (by) {
                case "date": r = Long.compare(a.lastModified(), b.lastModified()); break;
                case "size": r = Long.compare(a.isFile() ? a.length() : 0, b.isFile() ? b.length() : 0); break;
                case "type": r = ext(a).compareTo(ext(b)); if (r == 0) r = col.compare(a.getName(), b.getName()); break;
                default: r = col.compare(a.getName(), b.getName());
            }
            return desc ? -r : r;
        });
    }
}
