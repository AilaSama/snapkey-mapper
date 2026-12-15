package io.github.damienllado.snapkeymapper;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Text a stuck user pastes in a GitHub issue: phone, system, state of each setup step. Never the link or app chosen. */
final class Diagnostic {
    private static final String NEW_ISSUE = "https://github.com/AilaSama/snapkey-mapper/issues/new";
    /** Longest encoded body kept in the link: GitHub refuses very long addresses. */
    private static final int MAX_BODY = 6000;

    private Diagnostic() {}

    static void copy(Context c) {
        c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("SnapKey Mapper", text(c)));
        Toast.makeText(c, c.getString(R.string.diag_copied), Toast.LENGTH_LONG).show();
    }

    /**
     * Probes Google App voice activities, runs snapkey:gemini, and captures filtered ColorOS/Android logcat lines
     * (including recent Tasker launches if triggered right before) so we can pinpoint why ColorOS/Google stayed silent.
     */
    static void geminiProbe(android.app.Activity a) {
        StringBuilder sb = new StringBuilder();
        sb.append(device(a)).append('\n');
        android.content.pm.PackageManager pm = a.getPackageManager();
        for (String act : new String[]{Intent.ACTION_VOICE_COMMAND, "android.intent.action.VOICE_ASSIST", Intent.ACTION_ASSIST}) {
            sb.append("\n[Query ").append(act).append(" @ Google]\n");
            Intent q = new Intent(act).setPackage("com.google.android.googlequicksearchbox");
            java.util.List<android.content.pm.ResolveInfo> list = pm.queryIntentActivities(q, android.content.pm.PackageManager.MATCH_ALL);
            if (list == null || list.isEmpty()) {
                sb.append("  (none)\n");
            } else {
                for (android.content.pm.ResolveInfo ri : list) {
                    if (ri.activityInfo == null) continue;
                    sb.append("  ").append(ri.activityInfo.name)
                            .append(" exported=").append(ri.activityInfo.exported)
                            .append(" enabled=").append(ri.activityInfo.enabled)
                            .append(" perm=").append(ri.activityInfo.permission)
                            .append('\n');
                }
            }
        }
        sb.append("\n[Direct launch test]\n");
        try {
            Actions.run(a, Actions.GEMINI);
            sb.append("  Actions.run(snapkey:gemini) returned normally (no exception)\n");
        } catch (RuntimeException e) {
            sb.append("  EXCEPTION: ").append(e.getClass().getSimpleName()).append(": ").append(e.getMessage()).append('\n');
        }
        new Thread(() -> {
            try { Thread.sleep(800); } catch (InterruptedException ignore) {}
            sb.append("\n[Shizuku uid 2000 daemon]\n  ").append(ShizukuHelper.daemonStatus()).append('\n');
            sb.append("\n[Recent logcat (Google/ColorOS/Tasker/ATM)]\n");
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(
                    "VOICE_COMMAND|VOICE_ASSIST|ACTION_ASSIST|googlequicksearchbox|apps\\.bard|HandsFree|OplusAppStartup|AppQuickStart|ActivityTaskManager|START u0|Robin|OpaActivity|snapkeymapper|taskerm",
                    java.util.regex.Pattern.CASE_INSENSITIVE);
            java.util.List<String> matched = new java.util.ArrayList<>();
            try {
                Process shizukuDump = ShizukuHelper.dumpLogcatProcess(600);
                Process proc = shizukuDump != null ? shizukuDump
                        : new ProcessBuilder("logcat", "-d", "-t", "600", "-v", "time", "-b", "main,system,events")
                        .redirectErrorStream(true).start();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (p.matcher(line).find()) {
                            matched.add(line);
                            if (matched.size() > 70) matched.remove(0);
                        }
                    }
                }
            } catch (Exception e) {
                matched.add("logcat error: " + e.getMessage());
            }
            if (matched.isEmpty()) sb.append("  (no matching lines — check READ_LOGS permission)\n");
            for (String m : matched) sb.append(m).append('\n');
            String out = sb.toString();
            a.runOnUiThread(() -> {
                a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Gemini Probe", out));
                Toast.makeText(a, "已复制 Gemini 诊断日志到剪贴板", Toast.LENGTH_LONG).show();
                android.widget.ScrollView sv = new android.widget.ScrollView(a);
                android.widget.TextView tv = Ui.text(a, out, 10, Ui.ink);
                tv.setTypeface(Ui.mono);
                tv.setTextIsSelectable(true);
                int pad = Ui.dp(a, 14);
                tv.setPadding(pad, pad, pad, pad);
                sv.addView(tv);
                new android.app.AlertDialog.Builder(a)
                        .setTitle("Gemini 唤醒诊断（已自动复制）")
                        .setView(sv)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            });
        }, "gemini-probe").start();
    }

    static String text(Context c) {
        boolean[] s = SetupActivity.steps(c);
        return device(c)
                + "\nLanguage: " + java.util.Locale.getDefault().toLanguageTag()
                + "\nLog permission: " + s[0] + ", overlay: " + s[1] + ", battery: " + s[2] + ", native key off: " + s[3]
                + "\nSkipped checks: " + skipped(c)
                + "\nLast setup message: " + scrub(Prefs.setupResult(c)) + (Prefs.refused(c) ? " (refused by ColorOS)" : "")
                + "\nListening: " + ListenService.running + ", targets: single " + Prefs.hasTarget(c, "single") + ", double " + Prefs.hasTarget(c, "double") + ", triple " + Prefs.hasTarget(c, "triple") + ", long " + Prefs.hasTarget(c, "long")
                + "\nKey line: " + Prefs.pattern(c) + ", gesture shown: " + Prefs.gesture(c);
    }

    /** App version, phone and system: the top of every report. */
    static String device(Context c) {
        String version;
        try {
            version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            version = "?";
        }
        return "SnapKey Mapper " + version
                + "\nPhone: " + model() + " (" + Build.DEVICE + ")"
                + "\nSystem: Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + "), " + Build.DISPLAY
                + oplus();
    }

    /** Commercial name when the system gives it (OPPO and OnePlus: "OPPO Find X9 Pro"), with the model code. */
    static String model() {
        String name = prop("ro.vendor.oplus.market.name");
        if (name.equals("-")) name = prop("ro.product.marketname");
        return name.equals("-") ? Build.MANUFACTURER + " " + Build.MODEL : name + " (" + Build.MODEL + ")";
    }

    /** The key pattern the user found, for a new phone: only that line, never the capture (it holds other apps' logs). */
    static void shareKey(Context c, String pattern) {
        issue(c, "New key: " + model(), device(c) + "\n\nKey pattern:\n```\n" + pattern + "\n```");
    }

    static void askFix(Context c) {
        issue(c, "Doesn't work on " + model(), "What happens:\n\n\nDiagnostic:\n```\n" + text(c) + "\n```");
    }

    /** Opens a filled-in GitHub issue in the browser, which sends it (the lite edition has no INTERNET permission). No browser: copies the text. */
    private static void issue(Context c, String title, String body) {
        if (Uri.encode(body).length() > MAX_BODY) {
            String cut = "\n\n(Cut: too long for a link.)";
            while (Uri.encode(body + cut).length() > MAX_BODY) body = body.substring(0, body.length() - 100);
            body += cut;
        }
        Uri url = Uri.parse(NEW_ISSUE).buildUpon().appendQueryParameter("title", title)
                .appendQueryParameter("body", body).build();
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, url));
        } catch (ActivityNotFoundException e) {
            c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("SnapKey Mapper", title + "\n\n" + body));
            Toast.makeText(c, c.getString(R.string.report_copied), Toast.LENGTH_LONG).show();
        }
    }

    /** The setup message can quote a socket error: no address, no port, no long hexadecimal string in a public issue. */
    static String scrub(String message) {
        String m = message.replaceAll("\\d{1,3}(\\.\\d{1,3}){3}", "<ip>").replaceAll("[0-9a-fA-F]*:[0-9a-fA-F:]{2,}", "<ip>")
                .replaceAll("(?i)port \\d+", "port <n>").replaceAll(":\\d{2,5}\\b", ":<n>");
        return m.length() > 160 ? m.substring(0, 160) + "..." : m;
    }

    /** OPPO, OnePlus and realme share one base: OxygenOS 13 shows "13.0" in the display property, OxygenOS 12 only "V12" in the other. */
    private static String oplus() {
        String v = prop("ro.build.version.oplusrom.display");
        if (v.equals("-")) v = prop("ro.build.version.oplusrom");
        if (v.equals("-")) return "";
        return Build.MANUFACTURER.equalsIgnoreCase("OnePlus") ? ", OxygenOS " + v : ", ColorOS " + v;
    }

    private static String skipped(Context c) {
        StringBuilder b = new StringBuilder();
        for (String k : new String[]{"wifi", "dev", "notif", "sysopt", "battery"}) if (Prefs.skipped(c, k)) b.append(k).append(' ');
        return b.length() == 0 ? "none" : b.toString().trim();
    }

    /** System property readable by any app (getprop), empty when the phone does not have it. */
    private static String prop(String name) {
        try {
            Process p = new ProcessBuilder("getprop", name).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String l = r.readLine();
                return l == null || l.isEmpty() ? "-" : l;
            }
        } catch (Exception e) {
            return "-";
        }
    }
}
