package eu.pbg4444.archivetoopen;

import android.util.Log;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * ColorOS 17: turns the "Archive" button on the App info page back into "Open".
 *
 * Layers, so a ROM update that renames something doesn't kill the module:
 *   0. Flow hooks   - patch performOpenButton / updateAppArchiveAndRestoreButtonStatus after they
 *                     run (keeps Restore for archived apps, shows Open on system apps)
 *   1. Known hook   - AppInfoFeature#isSupportArchingFeature() -> false
 *   2. Discovery    - if that class/method is gone, scan Settings' dex for *AppInfo* classes
 *                     and hook any no-arg boolean method that looks like an archive feature check
 *   3. View patch   - if the page still shows an Archive button, swap it for Open at the view level
 */
public final class ArchiveToOpenModule extends XposedModule {
    static final String TAG = "ArchiveToOpen";
    static final String SETTINGS = "com.android.settings";

    private volatile boolean installed;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        log(Log.INFO, TAG, "module_loaded process=" + param.getProcessName()
                + " api=" + getApiVersion() + " framework=" + getFrameworkName()
                + "/" + getFrameworkVersion());
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!SETTINGS.equals(param.getPackageName()) || installed) return;
        installed = true;

        int hooked = 0;
        try {
            hooked = FeatureHooks.install(this, param.getClassLoader(), param.getApplicationInfo());
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "feature_hooks_failed", t);
        }
        log(Log.INFO, TAG, "feature hooks installed: " + hooked);

        try {
            int n = ArchiveFlowHooks.install(this, param.getClassLoader());
            log(Log.INFO, TAG, "flow hooks installed: " + n);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "flow hooks unavailable (ROM differs from 17.0.0): " + t);
        }

        try {
            ViewFallback.install(this);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "view_fallback_failed", t);
        }
    }
}
