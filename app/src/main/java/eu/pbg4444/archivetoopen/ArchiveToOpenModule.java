package eu.pbg4444.archivetoopen;

import android.content.pm.ApplicationInfo;
import android.util.Log;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * ColorOS 17: turns the "Archive" button on the App info page back into "Open".
 *
 * <p>Layers, so a ROM update that renames something doesn't kill the module:
 *
 * <ul>
 *   <li><b>0. Flow hooks</b>: patch performOpenButton / updateAppArchiveAndRestoreButtonStatus
 *       after they run (keeps Restore for archived apps, shows Open on system apps).
 *   <li><b>1/2. Fallback</b>: ONLY if layer 0 can't install. Force
 *       AppInfoFeature#isExpArchiveUiEnabled() (or whatever it is called in that build) to false,
 *       scanning Settings' dex for it if the class itself is gone. Archived apps lose Restore here.
 *   <li><b>3. View patch</b>: always on. If the page still shows an Archive button, swap it for
 *       Open.
 * </ul>
 *
 * <p>Hooks don't catch their own errors: exceptionMode=protective in module.prop makes the
 * framework log them and carry on with the stock result.
 */
public final class ArchiveToOpenModule extends XposedModule {
    static final String TAG = "ArchiveToOpen";
    static final String SETTINGS = "com.android.settings";
    static final String APP_INFO_FEATURE = "com.oplus.settings.feature.appmanager.AppInfoFeature";

    private volatile boolean installed;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        log(
                Log.INFO,
                TAG,
                "module_loaded process="
                        + param.getProcessName()
                        + " api="
                        + getApiVersion()
                        + " framework="
                        + getFrameworkName()
                        + "/"
                        + getFrameworkVersion());
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!SETTINGS.equals(param.getPackageName()) || installed) return;
        installed = true;

        // The feature hooks also change unrelated App info behaviour, so they are only a fallback.
        if (!installFlowHooks(param.getClassLoader())) {
            installFeatureHooks(param.getClassLoader(), param.getApplicationInfo());
        }
        installViewFallback();
    }

    private boolean installFlowHooks(ClassLoader cl) {
        try {
            ArchiveFlowHooks.install(this, cl);
            log(Log.INFO, TAG, "flow hooks installed");
            return true;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "flow hooks unavailable (ROM differs from 17.0.0): " + t);
            return false;
        }
    }

    private void installFeatureHooks(ClassLoader cl, ApplicationInfo settings) {
        try {
            int hooked = FeatureHooks.install(this, cl, settings);
            log(Log.INFO, TAG, "fallback feature hooks installed: " + hooked);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "feature_hooks_failed", t);
        }
    }

    private void installViewFallback() {
        try {
            ViewFallback.install(this);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "view_fallback_failed", t);
        }
    }
}
