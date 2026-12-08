package eu.pbg4444.archivetoopen;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.os.UserHandle;

import java.lang.reflect.Method;
import java.util.List;

/** Launching an app for a specific user (ColorOS clone / work profile), not just the main one. */
final class UserLaunch {
    private UserLaunch() { }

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

        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
        List<?> list = null;
        try {   // API 33+: (Intent, ResolveInfoFlags, UserHandle)
            Class<?> flags = Class.forName("android.content.pm.PackageManager$ResolveInfoFlags");
            Object f = flags.getMethod("of", long.class).invoke(null, 0L);
            Method m = PackageManager.class.getMethod("queryIntentActivitiesAsUser",
                    Intent.class, flags, UserHandle.class);
            list = (List<?>) m.invoke(pm, q, f, handle(userId));
        } catch (Throwable ignored) { }
        if (list == null) {
            try {   // older: (Intent, int, int)
                Method m = PackageManager.class.getMethod("queryIntentActivitiesAsUser",
                        Intent.class, int.class, int.class);
                list = (List<?>) m.invoke(pm, q, 0, userId);
            } catch (Throwable ignored) { }
        }
        if (list == null || list.isEmpty()) return null;
        ResolveInfo ri = (ResolveInfo) list.get(0);
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }

    static void start(Context c, Intent i, int userId) throws Throwable {
        if (userId == myUser()) {
            c.startActivity(i);
            return;
        }
        Method m = Context.class.getMethod("startActivityAsUser", Intent.class, UserHandle.class);
        m.invoke(c, i, handle(userId));
    }

    private static UserHandle handle(int userId) throws Throwable {
        return UserHandle.class.getConstructor(int.class).newInstance(userId);
    }
}
