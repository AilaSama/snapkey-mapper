package io.github.damienllado.snapkeymapper;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

/**
 * Executes system-level input keyevents (219 / --longpress 219) via Shizuku for native Gemini overlays on ColorOS 17 / Android 17,
 * provides kernel/native-filtered uid 2000 logcat streaming, and self-heals Google's GsaVoiceInteractionService binding after reboots.
 */
final class ShizukuHelper {
    static final int REQ_CODE = 1017;
    private static final String PKG_SHIZUKU = "moe.shizuku.privileged.api";
    private static final String PKG_GOOGLE = "com.google.android.googlequicksearchbox";
    private static final String GSA_VIS = "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService";
    private static final long BOUND_CHECK_INTERVAL_MS = 10 * 60_000L;
    private static volatile Method newProcessMethod;
    private static volatile long lastBoundCheckMs;
    private static final ExecutorService SHELL_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "shizuku-shell");
        t.setDaemon(true);
        return t;
    });

    // Checks whether GsaVoiceInteractionService is actively bound; if unbound (e.g. after reboot on ColorOS 17),
    // replicates toggling Default Digital Assistant -> None -> Google so SystemUI binds the service cleanly.
    private static final String ENSURE_BOUND_SH =
            "DUMP=$(dumpsys voiceinteraction 2>/dev/null); " +
            "if ! printf '%s' \"$DUMP\" | grep -q 'GsaVoiceInteractionService' || ! printf '%s' \"$DUMP\" | grep -q 'mBound=true'; then " +
            "cmd role remove-role-holder --user 0 android.app.role.ASSISTANT " + PKG_GOOGLE + " 2>/dev/null; " +
            "settings put secure voice_interaction_service \"\" 2>/dev/null; " +
            "settings put secure assistant \"\" 2>/dev/null; " +
            "sleep 0.25; " +
            "cmd role add-role-holder --user 0 android.app.role.ASSISTANT " + PKG_GOOGLE + " 2>/dev/null; " +
            "settings put secure voice_interaction_service " + GSA_VIS + " 2>/dev/null; " +
            "settings put secure assistant " + GSA_VIS + " 2>/dev/null; " +
            "sleep 0.55; " +
            "fi";

    private ShizukuHelper() {}

    static boolean running() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean granted() {
        try {
            return running() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    static void requestOrOpen(Activity a) {
        if (!running()) {
            Intent launch = a.getPackageManager().getLaunchIntentForPackage(PKG_SHIZUKU);
            if (launch != null) {
                a.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Toast.makeText(a, R.string.shizuku_start_first, Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(a, R.string.fail_shizuku_off, Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (granted()) {
            // Also proactively re-bind GsaVoiceInteractionService if unbound after reboot
            ensureAssistantBoundAsync(true);
            Toast.makeText(a, R.string.shizuku_ready_toast, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Shizuku.requestPermission(REQ_CODE);
        } catch (Throwable t) {
            Toast.makeText(a, R.string.fail_shizuku_perm, Toast.LENGTH_LONG).show();
        }
    }

    /** Proactively ensures GsaVoiceInteractionService is bound (throttled to avoid redundant dumpsys calls). */
    static void ensureAssistantBoundAsync() {
        ensureAssistantBoundAsync(false);
    }

    static void ensureAssistantBoundAsync(boolean force) {
        if (!granted()) return;
        long now = SystemClock.elapsedRealtime();
        if (!force && lastBoundCheckMs != 0 && now - lastBoundCheckMs < BOUND_CHECK_INTERVAL_MS) return;
        lastBoundCheckMs = now;
        runShellAsync(ENSURE_BOUND_SH);
    }

    /** Escapes POSIX ERE regex metacharacters so a literal key pattern is safe for "logcat -e". */
    static String escapeLogcatRegex(String literal) {
        if (literal == null || literal.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(literal.length() + 8);
        for (int i = 0; i < literal.length(); i++) {
            char ch = literal.charAt(i);
            if ("\\.^$|?*+()[]{}".indexOf(ch) >= 0) sb.append('\\');
            sb.append(ch);
        }
        return sb.toString();
    }

    /**
     * Builds the logcat argv array for continuous watching.
     * filterTier 2: --uid=1000 + -e <regex> (minimum CPU/battery — logd drops all non-system logs and logcat drops non-matching lines in C++)
     * filterTier 1: -e <regex> only (fallback if a ROM's logcat rejects --uid)
     * filterTier 0: unfiltered (Key Finder or final fallback)
     */
    static String[] buildLogcatCommand(String pattern, String pkgName, int filterTier) {
        List<String> args = new ArrayList<>(12);
        args.add("logcat");
        args.add("-v");
        args.add("brief");
        args.add("-v");
        args.add("uid");
        args.add("-T");
        args.add("1");
        args.add("-b");
        args.add("main,system,events");
        if (filterTier >= 2) {
            args.add("--uid=1000");
        }
        // Only apply -e when pattern targets the message body (not a raw header/tag line pasted with "):" or "I/")
        if (filterTier >= 1 && pattern != null && !pattern.isEmpty()
                && !pattern.contains("):") && !(pattern.length() > 2 && pattern.charAt(1) == '/')) {
            String expr = escapeLogcatRegex(pattern);
            if (pkgName != null && !pkgName.isEmpty()) {
                expr = expr + "|" + escapeLogcatRegex(pkgName) + ".*[Bb]ackground [Aa]ctivity";
            }
            args.add("-e");
            args.add(expr);
        }
        return args.toArray(new String[0]);
    }

    private static Process invokeNewProcess(String[] cmd) throws Exception {
        Method m = newProcessMethod;
        if (m == null) {
            m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            newProcessMethod = m;
        }
        return (Process) m.invoke(null, cmd, null, null);
    }

    /**
     * Spawns logcat under Shizuku (uid 2000 shell) with stderr redirected to /dev/null via "exec \"$@\"",
     * eliminating the need for a dedicated stderr-draining thread while keeping arguments free of shell quoting issues.
     */
    static Process startLogcatProcess(String[] logcatCmd) {
        if (!granted()) return null;
        try {
            String[] wrapped = new String[logcatCmd.length + 4];
            wrapped[0] = "sh";
            wrapped[1] = "-c";
            wrapped[2] = "exec \"$@\" 2>/dev/null";
            wrapped[3] = "_";
            System.arraycopy(logcatCmd, 0, wrapped, 4, logcatCmd.length);
            return invokeNewProcess(wrapped);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Runs a one-shot logcat dump via Shizuku (avoids LogAccessDialogActivity on Android 13–17). */
    static Process dumpLogcatProcess(int tailLines) {
        if (!granted()) return null;
        try {
            return invokeNewProcess(new String[]{"logcat", "-d", "-t", String.valueOf(tailLines), "-v", "time", "-b", "main,system,events"});
        } catch (Throwable t) {
            return null;
        }
    }

    /** Sends "input keyevent [--longpress] <code>" via Shizuku, auto-rebinding GsaVoiceInteractionService if needed. */
    static void keyEvent(Context c, int keyCode) {
        keyEvent(c, keyCode, false);
    }

    static void keyEvent(Context c, int keyCode, boolean longPress) {
        if (!running()) throw new Actions.Failed(R.string.fail_shizuku_off, null);
        if (!granted()) {
            if (c instanceof Activity) {
                try { Shizuku.requestPermission(REQ_CODE); } catch (Throwable ignore) {}
            }
            throw new Actions.Failed(R.string.fail_shizuku_perm, null);
        }
        String keyCmd = longPress
                ? "input keyevent --longpress " + keyCode
                : "input keyevent " + keyCode;
        long now = SystemClock.elapsedRealtime();
        boolean needBoundCheck = keyCode == 219 && (lastBoundCheckMs == 0 || now - lastBoundCheckMs > BOUND_CHECK_INTERVAL_MS);
        if (needBoundCheck) lastBoundCheckMs = now;
        String script = needBoundCheck ? (ENSURE_BOUND_SH + "; " + keyCmd) : keyCmd;
        runShellAsync(script);
    }

    private static void runShellAsync(String script) {
        SHELL_EXEC.execute(() -> {
            Process p = null;
            try {
                p = invokeNewProcess(new String[]{"sh", "-c", script});
                if (p != null) p.waitFor();
            } catch (Throwable ignore) {
                // Keep background listener resilient
            } finally {
                if (p != null) p.destroy();
            }
        });
    }
}
