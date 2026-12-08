package eu.pbg4444.archivetoopen;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Safety net, always on: after each layout of a Settings activity that shows an app page, make
 * sure the first button is Open instead of Archive. It does nothing when the flow hooks already
 * produced the right result.
 *
 * Works on the page's views, so it survives renamed classes: first by the layout ids
 * (recover_button = Archive/Restore, left_button = Open), and on ROMs without those ids by
 * looking for a button whose label is the Archive string.
 */
final class ViewFallback {
    private static final String TAG = ArchiveToOpenModule.TAG;
    private static final String SETTINGS = ArchiveToOpenModule.SETTINGS;

    private static final String ID_ARCHIVE = "recover_button";
    private static final String ID_OPEN = "left_button";
    private static final String[] OPEN_ICONS = {"ic_settings_open", "ic_open", "ic_launch", "ic_app_open"};
    private static final int MAX_LABEL_LEN = 24;
    private static final int MAX_LOGGED_TEXTS = 40;

    private static final Map<Activity, Boolean> ATTACHED =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Activity, String> LOGGED_MISS =
            Collections.synchronizedMap(new WeakHashMap<>());
    /** "pkg@user" -> has a launcher. Cleared on every resume so it only lives for one page visit. */
    private static final Map<String, Boolean> LAUNCHABLE = new ConcurrentHashMap<>();

    private static int archiveId = -1;      // resolved once per process; 0 = id doesn't exist
    private static int openId = -1;

    private ViewFallback() { }

    static void install(XposedModule m) throws Throwable {
        Method onResume = Activity.class.getDeclaredMethod("onResume");
        m.hook(onResume)
                .setId("ato_view_fallback")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    Object self = chain.getThisObject();
                    if (self instanceof Activity && SETTINGS.equals(((Activity) self).getPackageName())) {
                        onResumed(m, (Activity) self);
                    }
                    return result;
                });
    }

    private static void onResumed(XposedModule m, Activity a) {
        try {
            LAUNCHABLE.clear();
            if (ATTACHED.put(a, true) == null) {
                a.getWindow().getDecorView().getViewTreeObserver()
                        .addOnGlobalLayoutListener(() -> patchSafely(m, a));
            }
            patch(m, a);
        } catch (Throwable t) {
            m.log(Log.ERROR, TAG, "view_fallback_error", t);
        }
    }

    private static void patchSafely(XposedModule m, Activity a) {
        try {
            patch(m, a);
        } catch (Throwable t) {
            m.log(Log.ERROR, TAG, "view_fallback_patch_error", t);
        }
    }

    // ------------------------------------------------------------------------- patching

    private static void patch(XposedModule m, Activity a) {
        Resources r = a.getResources();
        if (archiveId < 0) {
            archiveId = r.getIdentifier(ID_ARCHIVE, "id", SETTINGS);
            openId = r.getIdentifier(ID_OPEN, "id", SETTINGS);
        }
        boolean haveIds = archiveId != 0 || openId != 0;
        View root = a.getWindow().getDecorView();
        View archive = archiveId != 0 ? root.findViewById(archiveId) : null;
        View open = openId != 0 ? root.findViewById(openId) : null;

        // Cheap exit for every other Settings page: no reflection, no tree walk.
        if (haveIds && archive == null && open == null) return;

        String pkg = PageInfo.packageName(a);
        if (pkg == null) return;
        Labels.init(a);
        int user = PageInfo.userId(a);
        boolean archiveShown = archive != null && archive.getVisibility() == View.VISIBLE;

        // Apps without an Archive button (system apps...) come with Open hidden as well. Show it
        // when the app can be launched and no Restore button is taking its slot.
        if (open != null && !archiveShown && open.getVisibility() != View.VISIBLE
                && launchable(a, pkg, user)) {
            open.setVisibility(View.VISIBLE);
            bindOpen(a, open, pkg, user, null);
            m.log(Log.INFO, TAG, "forced Open visible for " + pkg + " chain=" + ancestry(open));
            return;
        }

        // Archive button still showing: swap it for Open (Restore has another label: left alone).
        if (archiveShown && open != null && Labels.isArchive(firstText(archive))) {
            archive.setVisibility(View.GONE);
            open.setVisibility(View.VISIBLE);
            bindOpen(a, open, pkg, user, null);
            m.log(Log.INFO, TAG, "id patch: Archive -> Open for " + pkg);
            return;
        }

        // The ids are authoritative where they exist; the text search is for ROMs without them.
        if (!haveIds) patchByLabel(m, a, root, pkg, user);
    }

    private static void patchByLabel(XposedModule m, Activity a, View root, String pkg, int user) {
        List<TextView> hits = new ArrayList<>();
        List<String> otherTexts = new ArrayList<>();
        collectButtons(root, hits, otherTexts);

        for (TextView label : hits) {
            bindOpen(a, clickableAncestor(label), pkg, user, label);
            m.log(Log.INFO, TAG, "text patch for " + pkg);
        }
        if (!hits.isEmpty()) return;

        // Debug aid, once per page: what texts were there, so the Archive label can be added.
        String key = pkg + otherTexts;
        if (!key.equals(LOGGED_MISS.get(a))) {
            LOGGED_MISS.put(a, key);
            m.log(Log.INFO, TAG, "app page " + pkg + ": no Archive button. texts=" + otherTexts);
        }
    }

    /**
     * Turns {@code target} into a working Open button.
     * {@code label} is the text view to relabel (text-search path); null when the button
     * already has its own Open text (id path).
     */
    private static void bindOpen(Activity a, View target, String pkg, int user, TextView label) {
        TextView text = label != null ? label : firstTextView(target);
        if (text != null) {
            if (label != null || text.getText() == null || text.getText().length() == 0) {
                text.setText(Labels.open());
            }
            if (label != null) swapIcon(a, text);
        }

        // Only the enabled state: the theme draws the stock disabled look from it.
        boolean ok = launchable(a, pkg, user);
        target.setEnabled(ok);
        if (text != null && text != target) text.setEnabled(ok);

        target.setOnClickListener(v -> {
            try {
                Intent launch = UserLaunch.launchIntent(a, pkg, user);
                if (launch == null) throw new IllegalStateException("no launcher");
                UserLaunch.start(a, launch, user);
            } catch (Throwable t) {
                Toast.makeText(a, "Can't open this app", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static void swapIcon(Activity a, TextView text) {
        if (text.getCompoundDrawables()[1] == null) return;     // icon isn't on top: leave it
        Resources r = a.getResources();
        for (String name : OPEN_ICONS) {
            int id = r.getIdentifier(name, "drawable", SETTINGS);
            if (id == 0) continue;
            Drawable icon = r.getDrawable(id, a.getTheme()).mutate();
            ColorStateList tint = text.getCompoundDrawableTintList();
            if (tint != null) icon.setTintList(tint);
            text.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null);
            return;
        }
        // No open icon in Settings: keep the existing one.
    }

    /** Cached so a hidden Open on a non-launchable app doesn't cost an IPC on every layout. */
    private static boolean launchable(Activity a, String pkg, int user) {
        return LAUNCHABLE.computeIfAbsent(pkg + "@" + user,
                k -> UserLaunch.launchIntent(a, pkg, user) != null);
    }

    // --------------------------------------------------------------------------- views

    private static void collectButtons(View v, List<TextView> archiveHits, List<String> other) {
        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null && cs.length() > 0 && cs.length() <= MAX_LABEL_LEN) {
                if (Labels.isArchive(cs)) archiveHits.add((TextView) v);
                else if (other.size() < MAX_LOGGED_TEXTS) other.add(cs.toString());
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectButtons(g.getChildAt(i), archiveHits, other);
        }
    }

    /** The button container for a label: the nearest clickable view within three levels. */
    private static View clickableAncestor(TextView label) {
        View cur = label;
        for (int i = 0; i < 3 && !cur.isClickable() && cur.getParent() instanceof View; i++) {
            cur = (View) cur.getParent();
        }
        return cur.isClickable() ? cur : label;
    }

    private static TextView firstTextView(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = firstTextView(g.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }

    private static String firstText(View v) {
        TextView t = firstTextView(v);
        return t == null || t.getText() == null ? "" : t.getText().toString();
    }

    /** "Class(visibility)<Class(visibility)<..." from the view up, for debugging hidden parents. */
    private static String ancestry(View v) {
        StringBuilder sb = new StringBuilder();
        for (View p = v; p != null && sb.length() < 200;
             p = p.getParent() instanceof View ? (View) p.getParent() : null) {
            sb.append(p.getClass().getSimpleName()).append('(').append(p.getVisibility()).append(")<");
        }
        return sb.toString();
    }
}
