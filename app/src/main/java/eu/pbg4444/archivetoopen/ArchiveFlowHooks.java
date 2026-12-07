package eu.pbg4444.archivetoopen;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.util.Log;
import android.view.View;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Layer 0 - precise fix, written against the real Settings 17.0.0 code.
 *
 * In that build the overseas archive UI is gated by AppInfoFeature#isExpArchiveUiEnabled(), which
 * is only called from two public methods:
 *
 *   performOpenButton(Intent, AppButtonsPreferenceController)
 *       hides the Open button for EVERY app when the gate is on (that is why system apps lose
 *       Open). Without the gate it shows Open iff a launch intent exists.
 *   updateAppArchiveAndRestoreButtonStatus(AppButtonsPreferenceController)
 *       shows Restore for archived apps, Archive for archivable ones, nothing otherwise.
 *
 * Both are patched AFTER they run (nothing tiny/inlinable gets hooked):
 *   - not archived: Open = visible iff launchable (stock "non-archive" rule), Archive hidden
 *   - archived:     left completely alone, so the Restore button keeps working
 */
final class ArchiveFlowHooks {
    private static final String TAG = ArchiveToOpenModule.TAG;
    private static final String FEATURE = "com.oplus.settings.feature.appmanager.AppInfoFeature";
    private static final String CONTROLLER =
            "com.android.settings.applications.appinfo.AppButtonsPreferenceController";

    private ArchiveFlowHooks() { }

    static int install(XposedModule m, ClassLoader cl) throws Throwable {
        Class<?> feature = Class.forName(FEATURE, false, cl);
        Class<?> ctrl = Class.forName(CONTROLLER, false, cl);
        Method open = feature.getDeclaredMethod("performOpenButton", Intent.class, ctrl);
        Method update = feature.getDeclaredMethod("updateAppArchiveAndRestoreButtonStatus", ctrl);
        open.setAccessible(true);
        update.setAccessible(true);

        m.hook(open)
                .setId("ato_perform_open_button")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    try {
                        afterOpen(m, chain, r);
                    } catch (Throwable t) {
                        m.log(Log.ERROR, TAG, "afterOpen failed", t);
                    }
                    return r;
                });

        m.hook(update)
                .setId("ato_update_archive_restore")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    try {
                        afterUpdate(m, chain);
                    } catch (Throwable t) {
                        m.log(Log.ERROR, TAG, "afterUpdate failed", t);
                    }
                    return r;
                });

        m.log(Log.INFO, TAG, "hooked " + FEATURE + "#performOpenButton / #updateAppArchiveAndRestoreButtonStatus");
        return 2;
    }

    private static void afterOpen(XposedModule m, XposedInterface.Chain chain, Object result) {
        if (!(result instanceof Boolean) || !((Boolean) result)) return;   // feature not handling it
        Object controller = chain.getArgs().size() > 1 ? chain.getArg(1) : null;
        Boolean archived = isArchived(controller);
        if (archived == null || archived) return;                          // unknown or archived: stock

        Object feat = chain.getThisObject();
        View open = (View) field(feat, "mOpenButton");
        if (open == null) return;
        Intent intent = (Intent) chain.getArg(0);
        boolean launchable = intent != null;

        open.setVisibility(launchable ? View.VISIBLE : View.GONE);
        open.setEnabled(launchable);
        if (launchable && !open.hasOnClickListeners()) {
            // Stock normally wires this itself (user-aware). Only if it didn't, launch for the
            // page's user: ColorOS clone ("multi app") user id, else the controller's user id.
            final int user = pageUser(feat, controller);
            open.setOnClickListener(v -> {
                try { UserLaunch.start(v.getContext(), intent, user); } catch (Throwable ignored) { }
            });
        }
    }

    private static void afterUpdate(XposedModule m, XposedInterface.Chain chain) {
        Object controller = chain.getArg(0);
        Boolean archived = isArchived(controller);
        if (archived == null || archived) return;                          // keep Restore
        View recover = (View) field(chain.getThisObject(), "mRecoverButton");
        if (recover != null && recover.getVisibility() != View.GONE) recover.setVisibility(View.GONE);
    }

    private static int pageUser(Object feature, Object controller) {
        try {
            Object multi = field(feature, "mMultiAppUserId");
            if (multi instanceof Integer && (Integer) multi > 0) return (Integer) multi;
            Object uid = field(controller, "mUserId");
            if (uid instanceof Integer) return (Integer) uid;
        } catch (Throwable ignored) { }
        return UserLaunch.myUser();
    }

    // ----------------------------------------------------------------- reflection

    /** controller.mFragment.mAppEntry.info.isArchived, or null if it can't be read. */
    private static Boolean isArchived(Object controller) {
        try {
            Object frag = field(controller, "mFragment");
            Object entry = field(frag, "mAppEntry");
            Object info = field(entry, "info");
            if (!(info instanceof ApplicationInfo)) return null;
            Field f = ApplicationInfo.class.getField("isArchived");
            return f.getBoolean(info);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object field(Object o, String name) {
        if (o == null) return null;
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }
}
