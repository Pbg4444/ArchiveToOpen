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

import io.github.libxposed.api.XposedModule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Safety net, always on: after each layout of a Settings activity that shows an app page, make sure
 * the first button is Open instead of Archive. It does nothing when the flow hooks already produced
 * the right result.
 *
 * <p>Works on the page's views, so it survives renamed classes: first by the layout ids
 * (recover_button = Archive/Restore, left_button = Open), and on ROMs without those ids by looking
 * for a button whose label is the Archive string.
 */
final class ViewFallback {
    private static final String TAG = ArchiveToOpenModule.TAG;
    private static final String SETTINGS = ArchiveToOpenModule.SETTINGS;

    private static final String ID_ARCHIVE = "recover_button";
    private static final String ID_OPEN = "left_button";
    private static final String[] OPEN_ICONS = {
        "ic_settings_open", "ic_open", "ic_launch", "ic_app_open"
    };
    private static final int MAX_LABEL_LEN = 24;
    private static final int MAX_LOGGED_TEXTS = 40;

    private static final Set<Activity> ATTACHED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<Activity, String> LOGGED_MISS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** "pkg@user" -> has a launcher. Cleared on every resume, so it lives for one page visit. */
    private static final Map<String, Boolean> LAUNCHABLE = new ConcurrentHashMap<>();

    private static int archiveId = -1; // resolved once per process; 0 = id doesn't exist
    private static int openId = -1;

    private ViewFallback() {}

    static void install(XposedModule m) throws NoSuchMethodException {
        m.hook(Activity.class.getDeclaredMethod("onResume"))
                .setId("ato_view_fallback")
                .intercept(
                        chain -> {
                            Object result = chain.proceed();
                            if (chain.getThisObject() instanceof Activity a
                                    && SETTINGS.equals(a.getPackageName())) {
                                onResumed(m, a);
                            }
                            return result;
                        });
    }

    private static void onResumed(XposedModule m, Activity a) {
        LAUNCHABLE.clear();
        if (ATTACHED.add(a)) {
            a.getWindow()
                    .getDecorView()
                    .getViewTreeObserver()
                    .addOnGlobalLayoutListener(() -> patchSafely(m, a));
        }
        patchSafely(m, a);
    }

    /** The layout listener runs outside any hook, so nothing else would catch its errors. */
    private static void patchSafely(XposedModule m, Activity a) {
        try {
            patch(m, a);
        } catch (Throwable t) {
            m.log(Log.ERROR, TAG, "view_fallback_patch_error", t);
        }
    }

    // ------------------------------------------------------------------------- patching

    private static void patch(XposedModule m, Activity a) {
        if (archiveId < 0) {
            Resources r = a.getResources();
            archiveId = r.getIdentifier(ID_ARCHIVE, "id", SETTINGS);
            openId = r.getIdentifier(ID_OPEN, "id", SETTINGS);
        }
        // The ids are authoritative where they exist; the text search is for ROMs without them.
        boolean haveIds = archiveId != 0 || openId != 0;
        View root = a.getWindow().getDecorView();
        View open = openId != 0 ? root.findViewById(openId) : null;

        // Cheap exit for every other Settings page: no reflection, no tree walk.
        if (haveIds && open == null) return;

        String pkg = PageInfo.packageName(a);
        if (pkg == null) return;
        Labels.init(a);
        int user = PageInfo.userId(a);

        if (haveIds) {
            View archive = archiveId != 0 ? root.findViewById(archiveId) : null;
            patchById(m, a, archive, open, pkg, user);
        } else {
            patchByLabel(m, a, root, pkg, user);
        }
    }

    private static void patchById(
            XposedModule m, Activity a, View archive, View open, String pkg, int user) {
        if (archive != null && archive.getVisibility() == View.VISIBLE) {
            TextView label = firstTextView(archive);
            if (label == null || !Labels.isArchive(label.getText())) return; // Restore: leave it
            archive.setVisibility(View.GONE);
            m.log(Log.INFO, TAG, "id patch: Archive -> Open for " + pkg);
        } else {
            // Apps without an Archive button (system apps...) come with Open hidden as well.
            if (open.getVisibility() == View.VISIBLE || !launchable(a, pkg, user)) return;
            m.log(Log.INFO, TAG, "id patch: forced Open visible for " + pkg);
        }

        open.setVisibility(View.VISIBLE);
        TextView text = firstTextView(open);
        if (text != null && text.length() == 0) text.setText(Labels.open());
        bindOpen(a, open, text, pkg, user);
    }

    private static void patchByLabel(XposedModule m, Activity a, View root, String pkg, int user) {
        List<TextView> hits = new ArrayList<>();
        List<String> otherTexts = new ArrayList<>();
        collectButtons(root, hits, otherTexts);

        for (TextView label : hits) {
            label.setText(Labels.open());
            swapIcon(a, label);
            bindOpen(a, clickableAncestor(label), label, pkg, user);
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

    /** Makes {@code button} launch the app. {@code text} is its label view, if it has one. */
    private static void bindOpen(Activity a, View button, TextView text, String pkg, int user) {
        // Only the enabled state: the theme draws the stock disabled look from it.
        boolean ok = launchable(a, pkg, user);
        button.setEnabled(ok);
        if (text != null) text.setEnabled(ok);

        button.setOnClickListener(
                v -> {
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
        if (text.getCompoundDrawables()[1] == null) return; // icon isn't on top: leave it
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
        return LAUNCHABLE.computeIfAbsent(
                pkg + "@" + user, k -> UserLaunch.launchIntent(a, pkg, user) != null);
    }

    // --------------------------------------------------------------------------- views

    private static void collectButtons(View v, List<TextView> archiveHits, List<String> other) {
        if (v instanceof TextView text) {
            CharSequence cs = text.getText();
            if (cs != null && cs.length() > 0 && cs.length() <= MAX_LABEL_LEN) {
                if (Labels.isArchive(cs)) archiveHits.add(text);
                else if (other.size() < MAX_LOGGED_TEXTS) other.add(cs.toString());
            }
        }
        if (v instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) {
                collectButtons(g.getChildAt(i), archiveHits, other);
            }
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
        if (v instanceof TextView text) return text;
        if (v instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = firstTextView(g.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }
}
