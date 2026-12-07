package eu.pbg4444.archivetoopen;

import android.content.pm.ApplicationInfo;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

import dalvik.system.DexFile;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** Layers 1 and 2: make the "archiving supported" check return false. */
final class FeatureHooks {
    private static final String TAG = ArchiveToOpenModule.TAG;
    private static final String KNOWN_CLASS =
            "com.oplus.settings.feature.appmanager.AppInfoFeature";
    private static final String KNOWN_METHOD = "isSupportArchingFeature";

    private FeatureHooks() { }

    static int install(XposedModule m, ClassLoader cl, ApplicationInfo ai) {
        // Layer 1: the name that worked before 17.0.1.202.
        try {
            Class<?> c = Class.forName(KNOWN_CLASS, false, cl);
            int n = hookClass(m, c, true);
            if (n > 0) return n;
            m.log(Log.WARN, TAG, "known class present but method gone: " + dumpBooleans(c));
        } catch (ClassNotFoundException e) {
            m.log(Log.WARN, TAG, "known class not found, scanning dex");
        }

        // Layer 2: discovery.
        int total = 0;
        for (String name : scan(m, ai)) {
            try {
                Class<?> c = Class.forName(name, false, cl);
                total += hookClass(m, c, false);
            } catch (Throwable t) {
                m.log(Log.DEBUG, TAG, "skip " + name + ": " + t);
            }
        }
        return total;
    }

    private static int hookClass(XposedModule m, Class<?> c, boolean exactOnly) {
        int n = 0;
        for (Method md : c.getDeclaredMethods()) {
            if (md.getParameterCount() != 0 || md.getReturnType() != boolean.class) continue;
            if (Modifier.isAbstract(md.getModifiers())) continue;
            String lower = md.getName().toLowerCase();
            boolean match = exactOnly
                    ? md.getName().equals(KNOWN_METHOD)
                    : looksLikeArchiveCheck(lower);
            if (!match) continue;
            try {
                md.setAccessible(true);
                m.hook(md)
                        .setId("ato_" + c.getSimpleName() + "_" + md.getName())
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> Boolean.FALSE);
                m.log(Log.INFO, TAG, "hooked " + c.getName() + "#" + md.getName());
                n++;
            } catch (Throwable t) {
                m.log(Log.ERROR, TAG, "hook failed " + c.getName() + "#" + md.getName(), t);
            }
        }
        return n;
    }

    /** Needs "arch" (arching/archive) plus a "can this be shown" word, so state getters are left alone. */
    private static boolean looksLikeArchiveCheck(String n) {
        if (!n.contains("arch")) return false;
        if (n.contains("unarch") || n.contains("restor") || n.contains("isarchived")) return false;
        return n.contains("support") || n.contains("enable") || n.contains("show")
                || n.contains("allow") || n.contains("feature") || n.contains("visible")
                || n.contains("can");
    }

    @SuppressWarnings("deprecation")
    private static List<String> scan(XposedModule m, ApplicationInfo ai) {
        List<String> out = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        paths.add(ai.sourceDir);
        if (ai.splitSourceDirs != null) for (String s : ai.splitSourceDirs) paths.add(s);
        for (String p : paths) {
            DexFile df = null;
            try {
                df = new DexFile(p);
                Enumeration<String> e = df.entries();
                while (e.hasMoreElements()) {
                    String n = e.nextElement();
                    if (n.indexOf('$') >= 0 || !n.contains("AppInfo")) continue;
                    if (n.startsWith("com.oplus.settings")
                            || n.startsWith("com.android.settings.applications")) {
                        out.add(n);
                    }
                }
            } catch (Throwable t) {
                m.log(Log.WARN, TAG, "dex scan failed for " + p + ": " + t);
            } finally {
                if (df != null) try { df.close(); } catch (Throwable ignored) { }
            }
        }
        m.log(Log.INFO, TAG, "scan found " + out.size() + " AppInfo classes");
        return out;
    }

    private static String dumpBooleans(Class<?> c) {
        StringBuilder sb = new StringBuilder();
        for (Method md : c.getDeclaredMethods()) {
            if (md.getParameterCount() == 0 && md.getReturnType() == boolean.class) {
                sb.append(md.getName()).append(' ');
            }
        }
        return sb.toString();
    }
}
