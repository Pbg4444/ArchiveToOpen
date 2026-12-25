package eu.pbg4444.archivetoopen;

import android.content.Intent;
import android.view.View;

import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Layer 0 - precise fix, written against the real Settings 17.0.0 code.
 *
 * <p>In that build the overseas archive UI is gated by AppInfoFeature#isExpArchiveUiEnabled(),
 * which is only called from two public methods:
 *
 * <ul>
 *   <li>performOpenButton(Intent, AppButtonsPreferenceController) hides the Open button for EVERY
 *       app when the gate is on (that is why system apps lose Open). Without the gate it shows Open
 *       iff a launch intent exists.
 *   <li>updateAppArchiveAndRestoreButtonStatus(AppButtonsPreferenceController) shows Restore for
 *       archived apps, Archive for archivable ones, nothing otherwise.
 * </ul>
 *
 * <p>Both are patched AFTER they run (nothing tiny/inlinable gets hooked):
 *
 * <ul>
 *   <li>not archived: Open = visible iff launchable (stock "non-archive" rule), Archive hidden
 *   <li>archived: left completely alone, so the Restore button keeps working
 * </ul>
 */
final class ArchiveFlowHooks {
    private static final String CONTROLLER =
            "com.android.settings.applications.appinfo.AppButtonsPreferenceController";

    private ArchiveFlowHooks() {}

    /** Throws if this Settings build doesn't have the expected classes and methods. */
    static void install(XposedModule m, ClassLoader cl) throws ReflectiveOperationException {
        Class<?> feature = Class.forName(ArchiveToOpenModule.APP_INFO_FEATURE, false, cl);
        Class<?> controller = Class.forName(CONTROLLER, false, cl);
        Method performOpen =
                feature.getDeclaredMethod("performOpenButton", Intent.class, controller);
        Method updateArchive =
                feature.getDeclaredMethod("updateAppArchiveAndRestoreButtonStatus", controller);

        m.hook(performOpen)
                .setId("ato_perform_open_button")
                .intercept(
                        chain -> {
                            Object handled = chain.proceed();
                            if (Boolean.TRUE.equals(handled)) {
                                showOpen(
                                        chain.getThisObject(),
                                        (Intent) chain.getArg(0),
                                        chain.getArg(1));
                            }
                            return handled;
                        });

        m.hook(updateArchive)
                .setId("ato_update_archive_restore")
                .intercept(
                        chain -> {
                            Object result = chain.proceed();
                            hideArchive(chain.getThisObject(), chain.getArg(0));
                            return result;
                        });
    }

    private static void showOpen(Object feature, Intent launch, Object controller) {
        if (!isNotArchived(controller)) return;
        if (!(field(feature, "mOpenButton") instanceof View open)) return;

        boolean launchable = launch != null;
        open.setVisibility(launchable ? View.VISIBLE : View.GONE);
        open.setEnabled(launchable);
        if (launchable && !open.hasOnClickListeners()) {
            // 17.0.0 wires this itself (user-aware). If a build doesn't, use the page's user.
            int user = pageUser(feature, controller);
            open.setOnClickListener(
                    v -> {
                        try {
                            UserLaunch.start(v.getContext(), launch, user);
                        } catch (Throwable ignored) {
                            // Nothing to open after all: a dead button beats crashing Settings.
                        }
                    });
        }
    }

    /** The same button is Archive or Restore depending on the app; only Archive gets hidden. */
    private static void hideArchive(Object feature, Object controller) {
        if (isNotArchived(controller) && field(feature, "mRecoverButton") instanceof View archive) {
            archive.setVisibility(View.GONE);
        }
    }

    /** ColorOS clone ("multi app") user id if the page shows a clone, else the controller's. */
    private static int pageUser(Object feature, Object controller) {
        if (field(feature, "mMultiAppUserId") instanceof Integer clone && clone > 0) return clone;
        if (field(controller, "mUserId") instanceof Integer user) return user;
        return UserLaunch.myUser();
    }

    /** False for archived apps, and also when the state can't be read: both keep the stock UI. */
    private static boolean isNotArchived(Object controller) {
        Object appInfo = field(field(field(controller, "mFragment"), "mAppEntry"), "info");
        return Boolean.FALSE.equals(field(appInfo, "isArchived"));
    }

    /** Value of a possibly private or inherited field; null if it is missing or unreadable. */
    private static Object field(Object o, String name) {
        if (o == null) return null;
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException ignored) {
                // Declared further up, if at all.
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }
}
