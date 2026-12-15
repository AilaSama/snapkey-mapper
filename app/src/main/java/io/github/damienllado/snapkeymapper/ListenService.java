package io.github.damienllado.snapkeymapper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Foreground service: reads the system log with native logd/logcat filtering (--uid=1000 / -e) so the reader thread
 * sleeps at ~0% CPU until the side key is actually pressed. When Shizuku is authorized, logcat runs under uid 2000.
 */
public class ListenService extends Service {
    static volatile boolean running;
    static volatile boolean usingShizukuLog;
    private static volatile boolean quietChannelReady, alertChannelReady;
    private Process log;
    private static final Pattern RELEASE = Pattern.compile("eventTime=(\\d+)");
    private static final Pattern PRESS = Pattern.compile("downTime=(\\d+)");
    // "logcat -v uid" writes "I/Tag(  1000: 1234): ..." (or "system:" on some builds): the writer of the line
    private static final Pattern SYSTEM = Pattern.compile("^./[^(]*\\(\\s*(1000|system)\\s*:");
    private volatile long lastRelease, alreadySeen, lastDirectFire, streamStartedAt;
    private volatile int presses, reconnectAttempts, filterTier = 2;
    private volatile boolean stopRequested;
    private volatile String cachedPattern = "";
    private String pkgName;
    private SharedPreferences settings;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener = (sp, key) -> {
        if ("pattern".equals(key)) {
            String next = Prefs.pattern(this);
            if (!next.equals(cachedPattern)) {
                cachedPattern = next;
                filterTier = 2;
                if (!stopRequested && running) {
                    if (usingShizukuLog) ShizukuHelper.startDaemon(this);
                    else handler.post(this::startReader);
                }
            }
            return;
        }
        if (usingShizukuLog && key != null
                && (key.startsWith("single.") || key.startsWith("double.") || key.startsWith("triple.") || key.startsWith("long."))) {
            ShizukuHelper.syncConfig(this, false);
        }
    };
    private static final String[] SERIES = {"", "single", "double", "triple"};
    private volatile int count; // short presses in the current series
    private final Runnable pending = () -> {
        int n = count;
        count = 0;
        if (n > 0) fire(SERIES[n]);
    };

    /** Runs what this gesture does, if anything, and says so in the notification. */
    private void fire(String gesture) {
        if (!Prefs.hasTarget(this, gesture)) return;
        presses++;
        String failed;
        try {
            failed = History.run(this, gesture, true);
        } catch (RuntimeException e) {
            failed = getString(R.string.fail_other, e.getClass().getSimpleName()); // the listener must survive anything a step does
        }
        diagnostic(failed != null ? failed : getString(R.string.diag_requested));
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        pkgName = getPackageName();
        cachedPattern = Prefs.pattern(this);
        settings = getSharedPreferences("settings", Context.MODE_PRIVATE);
        settings.registerOnSharedPreferenceChangeListener(prefListener);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        stopRequested = false;
        cachedPattern = Prefs.pattern(this);
        boolean shizukuReady = ShizukuHelper.granted();
        String subtitle = getString(shizukuReady ? R.string.notif_listening_shizuku : R.string.notif_listening_text);
        startForeground(1, notification(this, getString(R.string.notif_listening_title), subtitle, 0),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        Timed.check(this, false);
        // On-demand callback from uid 2000 daemon for local-only phone actions (flashlight, ringer, timed silent)
        String runGesture = intent != null ? intent.getStringExtra("run_gesture") : null;
        if (runGesture != null && !runGesture.isEmpty()) {
            fire(runGesture);
        }
        if (shizukuReady) {
            // Hand off continuous watching to the HANS/tombstone-immune uid 2000 daemon (with native --uid=1000 -e filtering)
            Process prev = log;
            log = null;
            if (prev != null) prev.destroy();
            ShizukuHelper.ensureAssistantBoundAsync();
            if (!usingShizukuLog) {
                usingShizukuLog = ShizukuHelper.startDaemon(this);
            } else {
                ShizukuHelper.syncConfig(this, false);
            }
        } else if (log == null) {
            usingShizukuLog = false;
            filterTier = 2;
            startReader();
        }
        running = true;
        return usingShizukuLog ? START_STICKY : START_NOT_STICKY;
    }

    private void startReader() {
        Process prev = log;
        log = null;
        if (prev != null) prev.destroy();
        try {
            streamStartedAt = SystemClock.elapsedRealtime();
            final Process[] holder = new Process[1];
            holder[0] = Prefs.readLog(cachedPattern, pkgName, filterTier,
                    this::onLogLine, () -> handler.post(() -> onLogEnded(holder[0])));
            log = holder[0];
            usingShizukuLog = Prefs.lastLogUsedShizuku;
            if (presses == 0) {
                getSystemService(NotificationManager.class).notify(1, notification(this,
                        getString(R.string.notif_listening_title),
                        getString(usingShizukuLog ? R.string.notif_listening_shizuku : R.string.notif_listening_text), 0));
            }
        } catch (IOException e) {
            usingShizukuLog = false;
            warnStopped(this);
            stopSelf();
        }
    }

    private void onLogLine(String l) {
        // Diagnostic: Android logs the launches it blocks
        String pkg = pkgName != null ? pkgName : getPackageName();
        if (l.contains(pkg) && l.toLowerCase(java.util.Locale.ROOT).contains("background activity")) {
            diagnostic(getString(R.string.diag_blocked));
            return;
        }
        // Match either standard key-release lines (ACTION_UP + downTime/eventTime) or direct ColorOS event lines (e.g. PowerKey:onLongPress)
        String pattern = cachedPattern;
        if (pattern.isEmpty() || !l.contains(pattern)) return;
        // Any app can write to the log: only lines written by Android itself (uid 1000, "system") count,
        // so an app cannot fire the target by writing a fake key line
        if (!SYSTEM.matcher(l).find()) return;
        if (!l.contains("ACTION_UP")) {
            // Direct single-line ColorOS trigger (e.g. KEYLOG_SinglePowerKeyMonitor / PowerKey:onLongPress on ColorOS 17)
            if (pattern.startsWith("KEYCODE_")) return;
            long now = SystemClock.elapsedRealtime();
            if (now - lastDirectFire < 700) return;
            lastDirectFire = now;
            boolean wantsLong = pattern.toLowerCase(java.util.Locale.ROOT).contains("long");
            String directGesture = wantsLong && Prefs.hasTarget(this, "long") ? "long"
                    : Prefs.hasTarget(this, "single") ? "single"
                    : Prefs.hasTarget(this, "long") ? "long" : "double";
            fire(directGesture);
            return;
        }
        Matcher end = RELEASE.matcher(l), start = PRESS.matcher(l);
        if (!end.find() || !start.find()) return;
        long release = Long.parseLong(end.group(1)) / 1_000_000, press = Long.parseLong(start.group(1)) / 1_000_000;
        if (release == alreadySeen) return; // same press logged on several lines
        alreadySeen = release;
        long previous = lastRelease;
        lastRelease = release;
        boolean isLong = release - press >= 500;
        handler.removeCallbacks(pending);
        if (isLong) {
            count = 0; // a long press ends a series of short presses
            fire("long");
            return;
        }
        // a short press within 600 ms of the one before adds to the series; otherwise the series before was complete
        if (count > 0 && press - previous > 600) fire(SERIES[Math.min(count, 3)]);
        count = count > 0 && press - previous <= 600 ? Math.min(count + 1, 3) : 1;
        // wait (a bit more than 600 ms: the log comes late) only if a longer series opens something
        boolean longer = false;
        for (int n = count + 1; n <= 3; n++) longer |= Prefs.hasTarget(this, SERIES[n]);
        if (longer) handler.postDelayed(pending, 700);
        else pending.run();
    }

    private void onLogEnded(Process ended) {
        if (stopRequested || ended != log) return;
        log = null;
        long livedMs = SystemClock.elapsedRealtime() - streamStartedAt;
        // If native logcat filter flags (--uid / -e) failed immediately on an exotic ROM, downgrade filterTier cleanly
        if (livedMs < 2500 && filterTier > 0) {
            filterTier--;
            handler.postDelayed(() -> {
                if (!stopRequested && log == null) startReader();
            }, 300);
            return;
        }
        // Under Shizuku (uid 2000), reconnect automatically in the background without foreground consent dialogs
        if (ShizukuHelper.granted()) {
            if (livedMs > 10_000) reconnectAttempts = 0;
            if (reconnectAttempts < 8) {
                reconnectAttempts++;
                long delayMs = 1500L * Math.min(reconnectAttempts, 4);
                handler.postDelayed(() -> {
                    if (!stopRequested && log == null) startReader();
                }, delayMs);
                return;
            }
        }
        usingShizukuLog = false;
        warnStopped(this);
        stopSelf();
    }

    /** Shows in the notification how many presses were seen and what happened at the last one. */
    private void diagnostic(String lastState) {
        getSystemService(NotificationManager.class).notify(1, notification(this,
                getString(R.string.notif_count, presses), lastState, 0));
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) Recipes.clearCache();
    }

    @Override
    public void onDestroy() {
        running = false;
        boolean wasShizuku = usingShizukuLog;
        usingShizukuLog = false;
        stopRequested = true;
        if (settings != null) settings.unregisterOnSharedPreferenceChangeListener(prefListener);
        handler.removeCallbacksAndMessages(null);
        Process p = log;
        log = null;
        if (p != null) p.destroy();
        // Only terminate the uid 2000 daemon if the user explicitly paused listening (Quick Settings tile);
        // if ColorOS tears down ListenService under memory pressure, keep the uid 2000 daemon running!
        if (wasShizuku && Prefs.paused(this)) ShizukuHelper.stopDaemon();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    /** Stops and starts the listener from a screen on display: Android 13+ then grants again the log access a stale listener lost. */
    static void restart(android.app.Activity a, Runnable after) {
        ShizukuHelper.stopDaemon();
        a.stopService(new Intent(a, ListenService.class));
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (Prefs.pattern(a).isEmpty()) return;
            a.startForegroundService(new Intent(a, ListenService.class));
            Prefs.active(a, true);
            after.run();
        }, 500);
    }

    /** "Tap to restart" notification: after a reboot or if the system stopped the listener. */
    static void warnStopped(Context base) {
        Context c = Lang.wrap(base);
        c.getSystemService(NotificationManager.class)
                .notify(2, notification(c, c.getString(R.string.notif_stopped_title), c.getString(R.string.notif_stopped_text), Notification.FLAG_AUTO_CANCEL));
    }

    static Notification notification(Context c, String title, String text, int flags) {
        boolean quiet = flags == 0;
        if ((quiet && !quietChannelReady) || (!quiet && !alertChannelReady)) {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            // the ongoing notification Android requires is silent and without status bar icon; the "stopped" one stays visible
            nm.createNotificationChannel(new NotificationChannel(quiet ? "listen_quiet" : "listen", c.getString(R.string.channel_listen),
                    quiet ? NotificationManager.IMPORTANCE_MIN : NotificationManager.IMPORTANCE_LOW));
            if (quiet) quietChannelReady = true;
            else alertChannelReady = true;
        }
        Intent open = new Intent(c, MainActivity.class).putExtra("restart", !quiet);
        return new Notification.Builder(c, quiet ? "listen_quiet" : "listen")
                .setSmallIcon(android.R.drawable.ic_menu_send)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(PendingIntent.getActivity(c, flags, open,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(!quiet)
                .setOngoing(quiet)
                .build();
    }
}
