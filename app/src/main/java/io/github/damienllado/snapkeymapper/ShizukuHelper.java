package io.github.damienllado.snapkeymapper;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.widget.Toast;

import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;

/**
 * Executes system-level input keyevents (219 / --longpress 219) via Shizuku for native Gemini overlays on ColorOS 17 / Android 17,
 * and self-heals Google's GsaVoiceInteractionService binding when ColorOS unbinds it after a reboot (preventing result code -92).
 */
final class ShizukuHelper {
    static final int REQ_CODE = 1017;
    private static final String PKG_SHIZUKU = "moe.shizuku.privileged.api";
    private static final String PKG_GOOGLE = "com.google.android.googlequicksearchbox";
    private static final String GSA_VIS = "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService";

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
            ensureAssistantBoundAsync();
            Toast.makeText(a, R.string.shizuku_ready_toast, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Shizuku.requestPermission(REQ_CODE);
        } catch (Throwable t) {
            Toast.makeText(a, R.string.fail_shizuku_perm, Toast.LENGTH_LONG).show();
        }
    }

    /** Proactively ensures GsaVoiceInteractionService is bound (e.g. after reboot when Shizuku reconnects). */
    static void ensureAssistantBoundAsync() {
        if (!granted()) return;
        runShellAsync(ENSURE_BOUND_SH, "shizuku-rebind");
    }

    /**
     * Spawns logcat under Shizuku (uid 2000 shell). Unlike app-level READ_LOGS, shell uid 2000 is exempt from
     * Android 13–17 LogcatManagerService consent prompts and background revocation after leaving the app.
     */
    static Process startLogcatProcess() {
        if (!granted()) return null;
        try {
            Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            return (Process) m.invoke(null,
                    new String[]{"logcat", "-v", "brief", "-v", "uid", "-T", "1", "-b", "main,system,events"},
                    null, null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Runs a one-shot logcat dump via Shizuku (avoids LogAccessDialogActivity on Android 13–17). */
    static Process dumpLogcatProcess(int tailLines) {
        if (!granted()) return null;
        try {
            Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            return (Process) m.invoke(null,
                    new String[]{"logcat", "-d", "-t", String.valueOf(tailLines), "-v", "time", "-b", "main,system,events"},
                    null, null);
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
        String script = (keyCode == 219) ? (ENSURE_BOUND_SH + "; " + keyCmd) : keyCmd;
        runShellAsync(script, "shizuku-key-" + keyCode + (longPress ? "-long" : ""));
    }

    private static void runShellAsync(String script, String threadName) {
        new Thread(() -> {
            Process p = null;
            try {
                Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
                m.setAccessible(true);
                p = (Process) m.invoke(null, new String[]{"sh", "-c", script}, null, null);
                if (p != null) {
                    p.waitFor();
                }
            } catch (Throwable ignore) {
                // Keep background listener resilient
            } finally {
                if (p != null) p.destroy();
            }
        }, threadName).start();
    }
}
