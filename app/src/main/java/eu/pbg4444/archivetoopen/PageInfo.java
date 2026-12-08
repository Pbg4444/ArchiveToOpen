package eu.pbg4444.archivetoopen;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.UserHandle;

import java.lang.reflect.Method;
import java.util.List;

/** Which app (and which user's copy of it) a Settings activity is showing, if any. */
final class PageInfo {
    private static final String ARG_PACKAGE = "package";
    private static final String EXTRA_FRAGMENT_ARGS = ":settings:show_fragment_args";
    private static final String EXTRA_USER_ID = "userId";                       // ColorOS launcher
    private static final String EXTRA_USER_HANDLE = "android.intent.extra.user_handle";

    // Settings uses androidx fragments, which this module doesn't compile against: reflect, cache.
    private static Method getSupportFragmentManager, getFragments, getArguments;

    private PageInfo() { }

    /** Package shown by the top fragment or the launching intent; null on any other page. */
    static String packageName(Activity a) {
        String fromFragment = packageFromFragments(a);
        if (fromFragment != null) return fromFragment;

        Intent i = a.getIntent();
        if (i == null) return null;
        Uri data = i.getData();
        if (data != null && "package".equals(data.getScheme())) return data.getSchemeSpecificPart();
        Bundle args = i.getBundleExtra(EXTRA_FRAGMENT_ARGS);
        if (args != null && args.getString(ARG_PACKAGE) != null) return args.getString(ARG_PACKAGE);
        String p = i.getStringExtra(ARG_PACKAGE);
        return p != null ? p : i.getStringExtra(Intent.EXTRA_PACKAGE_NAME);
    }

    /** Same sources Settings reads: the "userId" extra, then user_handle; else the current user. */
    static int userId(Activity a) {
        Intent i = a.getIntent();
        if (i == null) return UserLaunch.myUser();

        int id = i.getIntExtra(EXTRA_USER_ID, -1);
        if (id >= 0) return id;
        try {
            Object handle = i.getParcelableExtra(EXTRA_USER_HANDLE);
            if (handle instanceof UserHandle) return UserLaunch.idOf((UserHandle) handle);
        } catch (Throwable ignored) {
            // Extra isn't a parcelable handle; try it as an int below.
        }
        id = i.getIntExtra(EXTRA_USER_HANDLE, -1);
        return id >= 0 ? id : UserLaunch.myUser();
    }

    private static String packageFromFragments(Activity a) {
        try {
            if (getSupportFragmentManager == null) {
                getSupportFragmentManager = a.getClass().getMethod("getSupportFragmentManager");
            }
            Object fm = getSupportFragmentManager.invoke(a);
            if (getFragments == null) getFragments = fm.getClass().getMethod("getFragments");
            List<?> fragments = (List<?>) getFragments.invoke(fm);
            for (int i = fragments.size() - 1; i >= 0; i--) {
                Object f = fragments.get(i);
                if (getArguments == null) getArguments = f.getClass().getMethod("getArguments");
                Bundle args = (Bundle) getArguments.invoke(f);
                String p = args == null ? null : args.getString(ARG_PACKAGE);
                if (p != null) return p;
            }
        } catch (Throwable ignored) {
            // Not a fragment host: fall back to the intent.
        }
        return null;
    }
}
