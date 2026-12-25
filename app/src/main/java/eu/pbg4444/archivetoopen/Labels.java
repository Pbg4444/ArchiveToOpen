package eu.pbg4444.archivetoopen;

import android.content.Context;
import android.content.res.Resources;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** The localized "Archive" labels to look for and the "Open" label to put in their place. */
final class Labels {
    private static final String SETTINGS = ArchiveToOpenModule.SETTINGS;

    private static final String[] ARCHIVE_RES = {
        "oplus_archive", "archive", "archive_app", "app_archive"
    };
    private static final String[] ARCHIVE_LITERALS = {"archive", "归档", "存档", "归档应用"};
    // launch_instant_app is what 17.0.0 itself puts on the Open button; the rest are guesses.
    private static final String[] OPEN_RES = {
        "launch_instant_app", "oplus_open", "launch", "open", "app_launch", "open_app"
    };
    private static final String[] SKIP_IN_NAME = {
        "unarchive", "restore", "dialog", "summary", "notification"
    };
    private static final int MAX_ARCHIVE_LEN = 24;
    private static final int MAX_OPEN_LEN = 16;

    private static Set<String> archive;
    private static String open;

    private Labels() {}

    /** Resolves the labels once per process. {@code c} must be a Settings context. */
    static synchronized void init(Context c) {
        if (archive != null) return;
        Resources r = c.getResources();

        Set<String> labels = new HashSet<>();
        for (String name : ARCHIVE_RES) addString(r, labels, name);
        addFromRStringClass(c, r, labels);
        Collections.addAll(labels, ARCHIVE_LITERALS);
        archive = labels;

        String found = null;
        for (int i = 0; i < OPEN_RES.length && found == null; i++) {
            int id = r.getIdentifier(OPEN_RES[i], "string", SETTINGS);
            if (id != 0 && r.getString(id).length() <= MAX_OPEN_LEN) found = r.getString(id);
        }
        open = found != null ? found : "Open";
    }

    static boolean isArchive(CharSequence text) {
        return archive != null && archive.contains(normalize(text));
    }

    static String open() {
        return open;
    }

    static String normalize(CharSequence s) {
        return s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
    }

    /** Any Settings string whose resource name mentions "archive" (but not restore/dialog/...). */
    private static void addFromRStringClass(Context c, Resources r, Set<String> out) {
        try {
            Class<?> rs = Class.forName(SETTINGS + ".R$string", false, c.getClassLoader());
            for (Field f : rs.getDeclaredFields()) {
                if (looksLikeArchiveLabel(f.getName())) addString(r, out, f.getName());
            }
        } catch (Throwable ignored) {
            // R class stripped: the fixed names and literals above still apply.
        }
    }

    private static boolean looksLikeArchiveLabel(String resName) {
        String n = resName.toLowerCase(Locale.ROOT);
        if (!n.contains("archive")) return false;
        for (String skip : SKIP_IN_NAME) if (n.contains(skip)) return false;
        return true;
    }

    private static void addString(Resources r, Set<String> out, String name) {
        try {
            int id = r.getIdentifier(name, "string", SETTINGS);
            if (id == 0) return;
            String s = r.getString(id);
            if (s.length() <= MAX_ARCHIVE_LEN) out.add(normalize(s));
        } catch (Throwable ignored) {
            // Not a plain string resource.
        }
    }
}
