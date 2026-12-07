package eu.pbg4444.archivetoopen;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Layer 3: after every layout of a Settings activity that shows an app page, replace any
 * visible Archive button with Open. Does nothing when layers 1/2 already worked.
 */
final class ViewFallback {
    private static final String TAG = ArchiveToOpenModule.TAG;
    private static final String SETTINGS = ArchiveToOpenModule.SETTINGS;

    private static final Map<Activity, Boolean> INSTALLED =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Activity, String> LOGGED =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static Set<String> sLabels;
    private static String sOpen;

    private ViewFallback() { }

    static void install(XposedModule m) throws Throwable {
        Method onResume = Activity.class.getDeclaredMethod("onResume");
        m.hook(onResume)
                .setId("ato_view_fallback")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    Object t = chain.getThisObject();
                    if (t instanceof Activity) {
                        Activity a = (Activity) t;
                        if (SETTINGS.equals(a.getPackageName())) {
                            try {
                                attach(m, a);
                                patch(m, a);
                            } catch (Throwable e) {
                                m.log(Log.ERROR, TAG, "view_fallback_error", e);
                            }
                        }
                    }
                    return r;
                });
    }

    private static void attach(XposedModule m, Activity a) {
        if (INSTALLED.put(a, true) != null) return;
        a.getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            try { patch(m, a); } catch (Throwable e) { m.log(Log.ERROR, TAG, "patch_error", e); }
        });
    }

    private static void patch(XposedModule m, Activity a) {
        String pkg = resolvePackage(a);
        if (pkg == null) return;                              // not an app info page
        Resources r = a.getResources();
        initStrings(r);
        View root = a.getWindow().getDecorView();

        // Known ids: recover_button (Archive) sits beside left_button (Open).
        int recoverId = r.getIdentifier("recover_button", "id", SETTINGS);
        int leftId = r.getIdentifier("left_button", "id", SETTINGS);
        View recover = recoverId != 0 ? root.findViewById(recoverId) : null;
        boolean recoverShown = recover != null && recover.getVisibility() == View.VISIBLE;

        // Apps without an Archive button (system apps...) come with Open hidden too.
        // Show it whenever the app can be launched and no Restore button is taking its place.
        if (leftId != 0 && !recoverShown) {
            View left = root.findViewById(leftId);
            if (left != null && left.getVisibility() != View.VISIBLE
                    && a.getPackageManager().getLaunchIntentForPackage(pkg) != null) {
                left.setVisibility(View.VISIBLE);
                makeOpen(a, left, pkg, null);
                StringBuilder chain = new StringBuilder();
                for (View p = left; p != null && chain.length() < 200; ) {
                    chain.append(p.getClass().getSimpleName()).append('(').append(p.getVisibility())
                            .append(")<");
                    p = p.getParent() instanceof View ? (View) p.getParent() : null;
                }
                m.log(Log.INFO, TAG, "forced Open visible for " + pkg + " chain=" + chain);
                return;
            }
        }

        if (recoverId != 0) {
            if (recoverShown
                    && sLabels.contains(norm(firstText(recover)))) {
                recover.setVisibility(View.GONE);
                View left = leftId != 0 ? root.findViewById(leftId) : null;
                if (left != null) {
                    left.setVisibility(View.VISIBLE);
                    makeOpen(a, left, pkg, null);
                    m.log(Log.INFO, TAG, "id patch: recover_button -> left_button for " + pkg);
                    return;
                }
            }
        }

        // Text-based: any button whose label is the Archive string.
        List<TextView> hits = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        collect(root, hits, seen);
        for (TextView tv : hits) {
            View target = tv;
            for (int i = 0; i < 3; i++) {
                if (target.isClickable()) break;
                if (!(target.getParent() instanceof View)) break;
                target = (View) target.getParent();
            }
            makeOpen(a, target, pkg, tv);
            m.log(Log.INFO, TAG, "text patch for " + pkg);
        }
        if (hits.isEmpty()) {
            String key = pkg + seen;
            if (!key.equals(LOGGED.get(a))) {
                LOGGED.put(a, key);
                m.log(Log.INFO, TAG, "app page " + pkg + ": no Archive button. texts=" + seen);
            }
        }
    }

    private static void makeOpen(Activity a, View target, String pkg, TextView label) {
        TextView tv = label != null ? label : findText(target);
        if (tv != null) {
            if (label != null || tv.getText() == null || tv.getText().length() == 0) {
                tv.setText(sOpen);
            }
            if (label != null) swapIcon(a, tv);
        }
        boolean ok = a.getPackageManager().getLaunchIntentForPackage(pkg) != null;
        // Don't touch alpha: the stock disabled look comes from the view's enabled state.
        target.setEnabled(ok);
        if (target != tv && tv != null) tv.setEnabled(ok);
        target.setOnClickListener(v -> {
            try {
                Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
                if (i == null) throw new IllegalStateException("no launcher");
                a.startActivity(i);
            } catch (Throwable t) {
                Toast.makeText(a, "Can't open this app", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static void swapIcon(Activity a, TextView tv) {
        Drawable[] d = tv.getCompoundDrawables();
        if (d[1] == null) return;
        Resources r = a.getResources();
        for (String n : new String[]{"ic_settings_open", "ic_open", "ic_launch", "ic_app_open"}) {
            int id = r.getIdentifier(n, "drawable", SETTINGS);
            if (id == 0) continue;
            Drawable icon = r.getDrawable(id, a.getTheme()).mutate();
            ColorStateList tint = tv.getCompoundDrawableTintList();
            if (tint != null) icon.setTintList(tint);
            tv.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null);
            return;
        }
    }

    // ------------------------------------------------------------------ helpers

    private static void collect(View v, List<TextView> hits, List<String> seen) {
        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null && cs.length() > 0 && cs.length() <= 24) {
                if (sLabels.contains(norm(cs.toString()))) hits.add((TextView) v);
                else if (seen.size() < 40) seen.add(cs.toString());
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), hits, seen);
        }
    }

    private static TextView findText(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = findText(g.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }

    private static String firstText(View v) {
        TextView t = findText(v);
        return t == null || t.getText() == null ? "" : t.getText().toString();
    }

    private static synchronized void initStrings(Resources r) {
        if (sLabels != null) return;
        Set<String> labels = new HashSet<>();
        for (String n : new String[]{"oplus_archive", "archive", "archive_app", "app_archive"}) {
            add(r, labels, n);
        }
        try {
            Class<?> rs = Class.forName(SETTINGS + ".R$string", false, r.getClass().getClassLoader());
            for (Field f : rs.getDeclaredFields()) {
                String n = f.getName().toLowerCase();
                if (n.contains("archive") && !n.contains("unarchive") && !n.contains("restore")
                        && !n.contains("dialog") && !n.contains("summary")
                        && !n.contains("notification")) {
                    add(r, labels, f.getName());
                }
            }
        } catch (Throwable ignored) { }
        Collections.addAll(labels, "archive", "归档", "存档", "归档应用");
        sLabels = labels;

        String open = null;
        for (String n : new String[]{"oplus_open", "launch", "open", "app_launch", "open_app"}) {
            int id = r.getIdentifier(n, "string", SETTINGS);
            if (id != 0) {
                String s = r.getString(id);
                if (s.length() <= 16) { open = s; break; }
            }
        }
        sOpen = open != null ? open : "Open";
    }

    private static void add(Resources r, Set<String> out, String name) {
        try {
            int id = r.getIdentifier(name, "string", SETTINGS);
            if (id != 0) {
                String s = r.getString(id);
                if (s.length() <= 24) out.add(norm(s));
            }
        } catch (Throwable ignored) { }
    }

    private static String norm(String s) { return s == null ? "" : s.trim().toLowerCase(); }

    private static String resolvePackage(Activity a) {
        try {
            Object fm = a.getClass().getMethod("getSupportFragmentManager").invoke(a);
            List<?> frs = (List<?>) fm.getClass().getMethod("getFragments").invoke(fm);
            for (int i = frs.size() - 1; i >= 0; i--) {
                Object f = frs.get(i);
                Bundle args = (Bundle) f.getClass().getMethod("getArguments").invoke(f);
                String p = args == null ? null : args.getString("package");
                if (p != null) return p;
            }
        } catch (Throwable ignored) { }
        Intent i = a.getIntent();
        if (i == null) return null;
        Uri d = i.getData();
        if (d != null && "package".equals(d.getScheme())) return d.getSchemeSpecificPart();
        Bundle fa = i.getBundleExtra(":settings:show_fragment_args");
        if (fa != null && fa.getString("package") != null) return fa.getString("package");
        String p = i.getStringExtra("package");
        return p != null ? p : i.getStringExtra(Intent.EXTRA_PACKAGE_NAME);
    }
}
