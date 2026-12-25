package eu.pbg4444.archivetoopen;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.os.UserHandle;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Launching an app for a specific user (ColorOS clone / work profile), not just the main one. The
 * hidden framework methods reflected here are ones Settings calls itself.
 */
final class UserLaunch {
    private UserLaunch() {}

    static int myUser() {
        return idOf(Process.myUserHandle());
    }

    /** UserHandle.getIdentifier() is hidden; hashCode() is documented to return the same id. */
    static int idOf(UserHandle h) {
        return h.hashCode();
    }

    /** Launcher intent for pkg as seen by {@code userId}, or null if it has none. */
    static Intent launchIntent(Context c, String pkg, int userId) {
        PackageManager pm = c.getPackageManager();
        if (userId == myUser()) return pm.getLaunchIntentForPackage(pkg);

        List<?> launchers;
        try {
            Method query =
                    PackageManager.class.getMethod(
                            "queryIntentActivitiesAsUser", Intent.class, int.class, int.class);
            launchers = (List<?>) query.invoke(pm, launcherIntent().setPackage(pkg), 0, userId);
        } catch (Throwable t) {
            return null;
        }
        if (launchers == null || launchers.isEmpty()) return null;
        ActivityInfo launcher = ((ResolveInfo) launchers.get(0)).activityInfo;
        return launcherIntent()
                .setComponent(new ComponentName(launcher.packageName, launcher.name))
                .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }

    static void start(Context c, Intent i, int userId) throws ReflectiveOperationException {
        if (userId == myUser()) {
            c.startActivity(i);
            return;
        }
        UserHandle user = UserHandle.class.getConstructor(int.class).newInstance(userId);
        Context.class
                .getMethod("startActivityAsUser", Intent.class, UserHandle.class)
                .invoke(c, i, user);
    }

    private static Intent launcherIntent() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    }
}
