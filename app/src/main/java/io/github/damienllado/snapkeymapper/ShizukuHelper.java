package io.github.damienllado.snapkeymapper;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.widget.Toast;

import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;

/** Executes system-level input keyevents (219 / 231) via Shizuku for native Gemini overlays on ColorOS 17 / Android 17. */
final class ShizukuHelper {
    static final int REQ_CODE = 1017;
    private static final String PKG_SHIZUKU = "moe.shizuku.privileged.api";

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
            Toast.makeText(a, R.string.shizuku_ready_toast, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Shizuku.requestPermission(REQ_CODE);
        } catch (Throwable t) {
            Toast.makeText(a, R.string.fail_shizuku_perm, Toast.LENGTH_LONG).show();
        }
    }

    /** Sends "input keyevent [--longpress] <code>" via Shizuku without blocking the UI thread. */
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
        String[] cmd = longPress
                ? new String[]{"input", "keyevent", "--longpress", String.valueOf(keyCode)}
                : new String[]{"input", "keyevent", String.valueOf(keyCode)};
        new Thread(() -> {
            Process p = null;
            try {
                Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
                m.setAccessible(true);
                p = (Process) m.invoke(null, cmd, null, null);
                if (p != null) {
                    p.waitFor();
                }
            } catch (Throwable ignore) {
                // Keep background listener resilient
            } finally {
                if (p != null) p.destroy();
            }
        }, "shizuku-key-" + keyCode + (longPress ? "-long" : "")).start();
    }
}
