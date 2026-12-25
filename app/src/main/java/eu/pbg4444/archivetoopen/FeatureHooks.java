package eu.pbg4444.archivetoopen;

import android.content.pm.ApplicationInfo;
import android.util.Log;

import dalvik.system.DexFile;

import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Layers 1 and 2: make the check that turns the archive UI on return false. */
final class FeatureHooks {
    private static final String TAG = ArchiveToOpenModule.TAG;

    /** The gate in 17.0.0, where isSupportArchingFeature() (other builds) has no effect on it. */
    private static final String KNOWN_GATE = "isExpArchiveUiEnabled";

    // Any other archive check needs "arch" (arching/archive) plus a "can this be shown" word. State
    // getters such as isArchived are left alone.
    private static final String[] CHECK_WORDS = {
        "support", "enable", "show", "allow", "feature", "visible", "can"
    };
    private static final String[] SKIP_WORDS = {"unarch", "restor", "isarchived"};

    private FeatureHooks() {}

    /** Returns the number of methods hooked. */
    static int install(XposedModule m, ClassLoader cl, ApplicationInfo settings) {
        // Layer 1: the known class. Exact gate if it's there, else everything that looks like one.
        try {
            Class<?> c = Class.forName(ArchiveToOpenModule.APP_INFO_FEATURE, false, cl);
            int hooked = forceFalse(m, c, KNOWN_GATE::equals);
            if (hooked == 0) hooked = forceFalse(m, c, FeatureHooks::looksLikeArchiveCheck);
            if (hooked > 0) return hooked;
            m.log(
                    Log.WARN,
                    TAG,
                    "known class has no archive check: "
                            + booleanGetters(c).stream()
                                    .map(Method::getName)
                                    .collect(Collectors.joining(" ")));
        } catch (ClassNotFoundException e) {
            m.log(Log.WARN, TAG, "known class not found, scanning dex");
        }

        // Layer 2: discovery.
        int hooked = 0;
        for (String name : findAppInfoClasses(m, settings)) {
            try {
                Class<?> c = Class.forName(name, false, cl);
                hooked += forceFalse(m, c, FeatureHooks::looksLikeArchiveCheck);
            } catch (Throwable t) {
                m.log(Log.DEBUG, TAG, "skip " + name + ": " + t);
            }
        }
        return hooked;
    }

    /** Makes every boolean getter of {@code c} whose name matches return false. */
    private static int forceFalse(XposedModule m, Class<?> c, Predicate<String> nameMatches) {
        int hooked = 0;
        for (Method getter : booleanGetters(c)) {
            if (!nameMatches.test(getter.getName())) continue;
            if (Modifier.isAbstract(getter.getModifiers())) continue;
            String fullName = c.getName() + "#" + getter.getName();
            try {
                m.hook(getter)
                        .setId("ato_" + c.getSimpleName() + "_" + getter.getName())
                        .intercept(chain -> false);
                m.log(Log.INFO, TAG, "hooked " + fullName);
                hooked++;
            } catch (Throwable t) {
                m.log(Log.ERROR, TAG, "hook failed " + fullName, t);
            }
        }
        if (hooked > 0) undoInlining(m, c);
        return hooked;
    }

    /**
     * These checks are one-liners that ART likes to inline, and an inlined copy skips the hook.
     * This covers callers in the same class; for the private 17.0.0 gate that is all of them.
     */
    private static void undoInlining(XposedModule m, Class<?> c) {
        for (Method caller : c.getDeclaredMethods()) {
            if ((caller.getModifiers() & (Modifier.ABSTRACT | Modifier.NATIVE)) != 0) continue;
            try {
                m.deoptimize(caller);
            } catch (Throwable t) {
                m.log(
                        Log.WARN,
                        TAG,
                        "deoptimize failed " + c.getName() + "#" + caller.getName() + ": " + t);
            }
        }
    }

    private static List<Method> booleanGetters(Class<?> c) {
        List<Method> getters = new ArrayList<>();
        for (Method method : c.getDeclaredMethods()) {
            if (method.getParameterCount() == 0 && method.getReturnType() == boolean.class) {
                getters.add(method);
            }
        }
        return getters;
    }

    private static boolean looksLikeArchiveCheck(String methodName) {
        String n = methodName.toLowerCase(Locale.ROOT);
        return n.contains("arch") && !containsAny(n, SKIP_WORDS) && containsAny(n, CHECK_WORDS);
    }

    private static boolean containsAny(String s, String[] words) {
        for (String word : words) if (s.contains(word)) return true;
        return false;
    }

    private static List<String> findAppInfoClasses(XposedModule m, ApplicationInfo settings) {
        List<String> apks = new ArrayList<>();
        apks.add(settings.sourceDir);
        if (settings.splitSourceDirs != null) Collections.addAll(apks, settings.splitSourceDirs);

        List<String> found = new ArrayList<>();
        for (String apk : apks) {
            try {
                addAppInfoClasses(apk, found);
            } catch (Throwable t) {
                m.log(Log.WARN, TAG, "dex scan failed for " + apk + ": " + t);
            }
        }
        m.log(Log.INFO, TAG, "scan found " + found.size() + " AppInfo classes");
        return found;
    }

    @SuppressWarnings("deprecation") // DexFile: no other API lists an APK's class names
    private static void addAppInfoClasses(String apk, List<String> out) throws Exception {
        DexFile dex = new DexFile(apk);
        try {
            for (Enumeration<String> names = dex.entries(); names.hasMoreElements(); ) {
                String n = names.nextElement();
                if (n.contains("AppInfo")
                        && n.indexOf('$') < 0
                        && (n.startsWith("com.oplus.settings")
                                || n.startsWith("com.android.settings.applications"))) {
                    out.add(n);
                }
            }
        } finally {
            dex.close();
        }
    }
}
