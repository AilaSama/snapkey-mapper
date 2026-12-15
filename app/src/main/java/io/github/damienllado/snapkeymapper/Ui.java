package io.github.damienllado.snapkeymapper;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Material Design 3 (Material You) design system: Dynamic Color tokens, tonal surfaces, pill buttons and segmented controls. */
final class Ui {
    static boolean night;
    // Material 3 color roles (mapped to system Dynamic Color on Android 12+, with M3 tonal fallback on Android 11)
    static int bg;                   // surface
    static int card;                 // surfaceContainerLow
    static int soft;                 // surfaceContainerHigh
    static int ink;                  // onSurface
    static int muted;                // onSurfaceVariant
    static int line;                 // outlineVariant
    static int accent;               // primary
    static int accentInk;            // onPrimary
    static int primaryContainer;     // primaryContainer
    static int onPrimaryContainer;   // onPrimaryContainer
    static int secondaryContainer;   // secondaryContainer
    static int onSecondaryContainer; // onSecondaryContainer
    static Typeface display, mono;

    static void init(Context c) {
        night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (night) {
                bg = sys(c, android.R.color.system_neutral1_900);
                card = blend(sys(c, android.R.color.system_neutral1_900), sys(c, android.R.color.system_neutral1_800), 0.55f);
                soft = sys(c, android.R.color.system_neutral2_800);
                ink = sys(c, android.R.color.system_neutral1_100);
                muted = sys(c, android.R.color.system_neutral2_200);
                line = sys(c, android.R.color.system_neutral2_700);
                accent = sys(c, android.R.color.system_accent1_200);
                accentInk = sys(c, android.R.color.system_accent1_800);
                primaryContainer = sys(c, android.R.color.system_accent1_700);
                onPrimaryContainer = sys(c, android.R.color.system_accent1_100);
                secondaryContainer = sys(c, android.R.color.system_accent2_700);
                onSecondaryContainer = sys(c, android.R.color.system_accent2_100);
            } else {
                bg = sys(c, android.R.color.system_neutral1_10);
                card = sys(c, android.R.color.system_neutral1_0);
                soft = sys(c, android.R.color.system_neutral2_100);
                ink = sys(c, android.R.color.system_neutral1_900);
                muted = sys(c, android.R.color.system_neutral2_700);
                line = sys(c, android.R.color.system_neutral2_200);
                accent = sys(c, android.R.color.system_accent1_600);
                accentInk = sys(c, android.R.color.system_neutral1_0);
                primaryContainer = sys(c, android.R.color.system_accent1_100);
                onPrimaryContainer = sys(c, android.R.color.system_accent1_900);
                secondaryContainer = sys(c, android.R.color.system_accent2_100);
                onSecondaryContainer = sys(c, android.R.color.system_accent2_900);
            }
        } else {
            // Material 3 tonal fallback palette (Android 11)
            bg = night ? 0xFF111412 : 0xFFF7FAF7;
            card = night ? 0xFF191D1A : 0xFFFFFFFF;
            soft = night ? 0xFF232925 : 0xFFEAEEEA;
            ink = night ? 0xFFE1E3DF : 0xFF191C1A;
            muted = night ? 0xFFC0C9C1 : 0xFF414942;
            line = night ? 0xFF414942 : 0xFFC0C9C1;
            accent = night ? 0xFF7FD9B0 : 0xFF006C4C;
            accentInk = night ? 0xFF003826 : 0xFFFFFFFF;
            primaryContainer = night ? 0xFF005138 : 0xFF9BF5CB;
            onPrimaryContainer = night ? 0xFF9BF5CB : 0xFF002115;
            secondaryContainer = night ? 0xFF354B40 : 0xFFCFE9D9;
            onSecondaryContainer = night ? 0xFFCFE9D9 : 0xFF0B1F16;
        }
        // Native Material 3 bold sans-serif (supports Latin + CJK cleanly without bundling a 400 KB font file)
        if (display == null) display = Typeface.create(Typeface.SANS_SERIF, 700, false);
        if (mono == null) mono = Typeface.MONOSPACE;
    }

    private static int sys(Context c, int res) { return c.getColor(res); }

    private static int blend(int a, int b, float ratio) {
        float inv = 1f - ratio;
        int r = (int) (((a >> 16) & 0xFF) * inv + ((b >> 16) & 0xFF) * ratio);
        int g = (int) (((a >> 8) & 0xFF) * inv + ((b >> 8) & 0xFF) * ratio);
        int bl = (int) ((a & 0xFF) * inv + (b & 0xFF) * ratio);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    static int alpha(int color, int a) { return (color & 0x00FFFFFF) | ((a & 0xFF) << 24); }

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable shape(Context c, int fill, float radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) g.setStroke(dp(c, 1), stroke);
        return g;
    }

    static void ripple(View v, GradientDrawable bgShape) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(alpha(accent, 0x26)), bgShape, null));
    }

    /** Material 3 Filled Tonal Card (Extra Large 28dp shape, flat surfaceContainerLow). */
    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 20);
        l.setPadding(p, p, p, p);
        l.setBackground(shape(c, card, 28, night ? alpha(line, 0x55) : alpha(line, 0x77)));
        return l;
    }

    static TextView title(Context c, String t) {
        TextView v = text(c, t, 19, ink);
        v.setTypeface(display);
        v.setLetterSpacing(-0.01f);
        return v;
    }

    static TextView body(Context c, String t) {
        TextView v = text(c, t, 14, muted);
        v.setLineSpacing(0, 1.25f);
        return v;
    }

    static TextView text(Context c, String t, float sp, int color) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    /** Material 3 Pill Button: Filled (primary) when filled=true, Filled Tonal (secondaryContainer) when filled=false. */
    static TextView button(Context c, String t, boolean filled, View.OnClickListener l) {
        TextView b = text(c, t, 14.5f, filled ? accentInk : onSecondaryContainer);
        b.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 50));
        b.setPadding(dp(c, 22), 0, dp(c, 22), 0);
        ripple(b, shape(c, filled ? accent : secondaryContainer, 25, 0));
        b.setOnClickListener(l);
        return b;
    }

    /** Material 3 Outlined Pill Button for secondary/utility actions (Test, Clear). */
    static TextView outlinedButton(Context c, String t, View.OnClickListener l) {
        TextView b = text(c, t, 14, accent);
        b.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 46));
        b.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        ripple(b, shape(c, 0, 23, line));
        b.setOnClickListener(l);
        return b;
    }

    /** Material 3 Assist / Status Pill Chip. */
    static TextView chip(Context c, String t, int fill, int textColor, View.OnClickListener l) {
        TextView v = text(c, t, 12.5f, textColor);
        v.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setMinHeight(dp(c, 34));
        v.setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 6));
        ripple(v, shape(c, fill, 17, 0));
        if (l != null) v.setOnClickListener(l);
        return v;
    }

    /** Material 3 Filled Tonal Input Field. */
    static EditText field(Context c, String value, String hint) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setHint(hint);
        e.setTextSize(14);
        e.setTextColor(ink);
        e.setHintTextColor(muted);
        e.setTypeface(mono);
        e.setBackground(shape(c, soft, 24, 0));
        e.setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        return e;
    }

    /** Gap above a child of a vertical layout. */
    static <T extends View> T add(LinearLayout parent, T child, float topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(parent.getContext(), topDp);
        parent.addView(child, lp);
        return child;
    }

    /** Lucide "copy" icon at the top right of a field that holds a command; turns into a check mark for a second. */
    static ImageView copyIcon(Context c, java.util.function.Supplier<String> text) {
        ImageView icon = new ImageView(c);
        icon.setImageResource(R.drawable.ic_copy);
        icon.setColorFilter(muted);
        icon.setPadding(dp(c, 7), dp(c, 7), dp(c, 7), dp(c, 7));
        icon.setContentDescription(c.getString(R.string.perm_copy));
        ripple(icon, shape(c, 0, 18, 0));
        icon.setOnClickListener(v -> {
            String t = text.get();
            if (t == null) return;
            c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("command", t));
            icon.setImageResource(R.drawable.ic_check);
            icon.setColorFilter(accent);
            icon.postDelayed(() -> { icon.setImageResource(R.drawable.ic_copy); icon.setColorFilter(muted); }, 1500);
        });
        return icon;
    }

    static FrameLayout.LayoutParams copyIconParams(Context c) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(c, 36), dp(c, 36), Gravity.TOP | Gravity.END);
        lp.setMargins(0, dp(c, 4), dp(c, 4), 0);
        return lp;
    }

    /** Full-screen vertical page that keeps its content out of the system bars (Android 15+ edge-to-edge). */
    static LinearLayout page(Activity a) {
        init(a);
        a.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(bg));
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(0, sys.top, 0, sys.bottom);
            return insets;
        });
        return root;
    }

    /** Call after setContentView: dark icons in the status and navigation bars in the light theme. */
    static void barsAppearance(Activity a) {
        int bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        a.getWindow().getInsetsController().setSystemBarsAppearance(night ? 0 : bars, bars);
    }

    /** Opens a settings screen; the Settings app highlights the line whose key is given (AOSP keys, ignored if unknown). */
    static void openSetting(Context c, String action, String highlight) {
        android.content.Intent i = new android.content.Intent(action).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        if (highlight != null) {
            i.putExtra(":settings:fragment_args_key", highlight);
            android.os.Bundle args = new android.os.Bundle();
            args.putString(":settings:fragment_args_key", highlight);
            i.putExtra(":settings:show_fragment_args", args);
        }
        open(c, i);
    }

    /** Opens the first screen this phone has; the main Settings screen if none (some ROMs remove or rename screens). */
    static void open(Context c, android.content.Intent... screens) {
        for (android.content.Intent i : screens) {
            try {
                c.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (RuntimeException e) { // ActivityNotFoundException, SecurityException
            }
        }
        try {
            c.startActivity(new android.content.Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            android.widget.Toast.makeText(c, android.provider.Settings.ACTION_SETTINGS, android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /** Rounded tile with the logo of an app or of an Android function. */
    static ImageView logo(Context c, Recipes.App app, int sizeDp) {
        ImageView v = new ImageView(c);
        v.setContentDescription(app.name);
        android.graphics.drawable.Drawable real = app.icon(c);
        if (real != null) {
            v.setImageDrawable(real);
            return v;
        }
        int id = c.getResources().getIdentifier(app.logo, "drawable", c.getPackageName());
        if (id != 0) v.setImageResource(id);
        int pad = dp(c, sizeDp * 0.22f);
        v.setPadding(pad, pad, pad, pad);
        v.setBackground(shape(c, app.system ? primaryContainer : soft, sizeDp * 0.34f, 0));
        if (app.system) v.setColorFilter(onPrimaryContainer);
        return v;
    }

    /** The real icon of what a step opens: the app, the library app a link comes from, or the app that handles the link on this phone. Empty when there is none. */
    static ImageView stepIcon(Context c, Prefs.Step s, int sizeDp) {
        if (!s.app) {
            Recipes.Recipe r = Recipes.forLink(c, s.value);
            if (r != null) return logo(c, r.app, sizeDp);
        }
        ImageView v = new ImageView(c);
        try {
            if (s.app) {
                v.setImageDrawable(c.getPackageManager().getApplicationIcon(s.value));
            } else {
                android.content.pm.ResolveInfo ri = c.getPackageManager().resolveActivity(Prefs.intent(c, s.value), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
                if (ri != null && !ri.activityInfo.packageName.equals("android")) v.setImageDrawable(ri.activityInfo.applicationInfo.loadIcon(c.getPackageManager()));
            }
        } catch (RuntimeException | android.content.pm.PackageManager.NameNotFoundException e) {
            // no icon: nothing is drawn
        }
        return v;
    }

    /** Material 3 Pill Segmented Button with tonal active indicator and checkmark. */
    static final class Segmented extends LinearLayout {
        interface Choice { void picked(int index); }
        private final TextView[] items;
        private final String[] labels;

        Segmented(Context c, String[] labels, int selected, Choice onPick) {
            super(c);
            this.labels = labels;
            setBackground(shape(c, soft, 24, line));
            int pad = dp(c, 4);
            setPadding(pad, pad, pad, pad);
            items = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int index = i;
                TextView t = text(c, labels[i], 13.5f, ink);
                t.setGravity(Gravity.CENTER);
                t.setMinHeight(dp(c, 42));
                t.setSingleLine();
                t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
                t.setOnClickListener(v -> { select(index); onPick.picked(index); });
                addView(t, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                items[i] = t;
            }
            select(selected);
        }

        void select(int index) {
            for (int i = 0; i < items.length; i++) {
                boolean on = i == index;
                items[i].setText(on ? "✓ " + labels[i] : labels[i]);
                items[i].setBackground(on ? shape(getContext(), secondaryContainer, 20, 0) : null);
                items[i].setTextColor(on ? onSecondaryContainer : muted);
            }
        }
    }
}
