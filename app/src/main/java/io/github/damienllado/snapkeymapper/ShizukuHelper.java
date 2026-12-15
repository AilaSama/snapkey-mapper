package io.github.damienllado.snapkeymapper;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

/**
 * Shizuku (uid 2000 shell) backend for ColorOS 17 / Android 17:
 * 1. Runs a HANS/tombstone-immune, natively filtered (--uid=1000 -e) key-watcher daemon directly inside uid 2000
 *    so side-key presses fire immediately inside ANY foreground app even if ColorOS freezes SnapKey Mapper's Java process.
 * 2. Executes system-level KEYCODE_ASSIST (219 / --longpress 219) and self-heals Google's GsaVoiceInteractionService
 *    binding after reboots (preventing result code -92).
 */
final class ShizukuHelper {
    static final int REQ_CODE = 1017;
    private static final String PKG_SHIZUKU = "moe.shizuku.privileged.api";
    private static final String PKG_GOOGLE = "com.google.android.googlequicksearchbox";
    private static final String GSA_VIS = "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService";
    private static final String CFG_PATH = "/data/local/tmp/skm_config.sh";
    private static final String DAEMON_SH = "/data/local/tmp/skm_daemon.sh";
    private static final String DAEMON_PID = "/data/local/tmp/skm_daemon.pid";
    private static final String LOGCAT_PID = "/data/local/tmp/skm_logcat.pid";
    private static final String TIMER_PID = "/data/local/tmp/skm_timer.pid";
    private static final String BOUND_TS = "/data/local/tmp/skm_bound_ts";
    private static final long BOUND_CHECK_INTERVAL_MS = 10 * 60_000L;
    private static volatile Method newProcessMethod;
    private static volatile long lastBoundCheckMs;
    private static volatile String lastSyncedConfig = "";
    private static volatile String lastSyncedPattern = "";
    private static final ExecutorService SHELL_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "shizuku-shell");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService DAEMON_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "shizuku-daemon-ctrl");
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
            // Also proactively re-bind GsaVoiceInteractionService if unbound after reboot and refresh daemon config
            ensureAssistantBoundAsync(true);
            syncConfig(a, true);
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

    /** Safely single-quotes an arbitrary string for Android /system/bin/sh (mksh). */
    static String shQuote(String s) {
        return "'" + (s == null ? "" : s).replace("'", "'\\''") + "'";
    }

    /** True when pattern targets the log message body (safe for "logcat -e"), not a pasted header/tag line. */
    static boolean canUseRegexFilter(String pattern) {
        return pattern != null && !pattern.isEmpty()
                && !pattern.contains("):") && !(pattern.length() > 2 && pattern.charAt(1) == '/');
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
        if (filterTier >= 1 && canUseRegexFilter(pattern)) {
            String expr = escapeLogcatRegex(pattern);
            if (pkgName != null && !pkgName.isEmpty()) {
                expr = expr + "|" + escapeLogcatRegex(pkgName) + ".*[Bb]ackground [Aa]ctivity";
            }
            args.add("-e");
            args.add(expr);
        }
        return args.toArray(new String[0]);
    }

    private static boolean isShellHandledAction(String link) {
        return Actions.UNLOCKED_ONLY.equals(link)
                || Actions.GEMINI.equals(link)
                || Actions.GEMINI_VOICE.equals(link)
                || "snapkey:play-pause".equals(link)
                || "snapkey:next".equals(link)
                || "snapkey:previous".equals(link);
    }

    /** Serializes current key pattern, native logcat filter, and gesture commands into /data/local/tmp/skm_config.sh. */
    static String buildConfigScript(Context c) {
        String pat = Prefs.pattern(c);
        String filterExpr = canUseRegexFilter(pat) ? escapeLogcatRegex(pat) : "";
        StringBuilder sb = new StringBuilder();
        sb.append("PAT=").append(shQuote(pat)).append('\n');
        sb.append("FILTER_EXPR=").append(shQuote(filterExpr)).append('\n');
        for (String g : Prefs.GESTURES) {
            List<Prefs.Step> chain = Prefs.chain(c, g);
            boolean has = !chain.isEmpty();
            sb.append("HAS_").append(g).append('=').append(has ? '1' : '0').append('\n');
            sb.append("CMD_").append(g).append('=').append(shQuote(has ? buildGestureCommand(c, g, chain) : "")).append('\n');
        }
        return sb.toString();
    }

    private static String buildGestureCommand(Context c, String gesture, List<Prefs.Step> chain) {
        // If any step requires local Android SDK APIs (flashlight, ringer, timed silent), delegate the whole gesture
        // to ListenService via AMS (which unfreezes the app on demand) so mixed chains never double-fire steps.
        for (Prefs.Step s : chain) {
            if (!s.app && s.value.startsWith(Actions.SCHEME) && !isShellHandledAction(s.value)) {
                return "am start-foreground-service -n "
                        + shQuote(c.getPackageName() + "/.ListenService")
                        + " --es run_gesture " + shQuote(gesture)
                        + " >/dev/null 2>&1";
            }
        }
        boolean unlockedOnly = false;
        StringBuilder body = new StringBuilder();
        for (Prefs.Step s : chain) {
            if (!s.app && Actions.UNLOCKED_ONLY.equals(s.value)) {
                unlockedOnly = true;
                continue;
            }
            if (body.length() > 0) body.append("; ");
            if (s.app) {
                body.append("open_app ").append(shQuote(s.value));
            } else if (Actions.GEMINI.equals(s.value)) {
                body.append("ensure_gemini; input keyevent 219");
            } else if (Actions.GEMINI_VOICE.equals(s.value)) {
                body.append("ensure_gemini; input keyevent --longpress 219");
            } else if ("snapkey:play-pause".equals(s.value)) {
                body.append("input keyevent 85");
            } else if ("snapkey:next".equals(s.value)) {
                body.append("input keyevent 87");
            } else if ("snapkey:previous".equals(s.value)) {
                body.append("input keyevent 88");
            } else if (s.value.startsWith("intent:")) {
                body.append("am start ").append(shQuote(s.value)).append(" >/dev/null 2>&1");
            } else {
                body.append("am start -a android.intent.action.VIEW -d ").append(shQuote(s.value)).append(" >/dev/null 2>&1");
            }
        }
        if (body.length() == 0) return "";
        if (!unlockedOnly) return body.toString();
        return "if is_unlocked; then " + body + "; fi";
    }

    /**
     * Generates the persistent uid 2000 shell daemon script (written to /data/local/tmp/skm_daemon.sh).
     * Immune to ColorOS HANS/tombstone freezing, uses native --uid=1000 -e logcat filtering (0% idle CPU),
     * and avoids mksh nested-quote/subshell-PID/32-bit-overflow pitfalls.
     */
    static String buildDaemonScript() {
        return "export PATH=/system/bin:/system/xbin:/vendor/bin:$PATH\n" +
                "trap '' HUP\n" +
                "exec </dev/null >/dev/null 2>&1\n" +
                "echo $$ > " + DAEMON_PID + "\n" +
                "ensure_gemini() {\n" +
                "  now_s=$(date +%s 2>/dev/null); [ -z \"$now_s\" ] && now_s=0\n" +
                "  last_s=$(cat " + BOUND_TS + " 2>/dev/null); [ -z \"$last_s\" ] && last_s=0\n" +
                "  if [ \"$last_s\" -gt 0 ] && [ $((now_s - last_s)) -lt 600 ] && [ $((now_s - last_s)) -ge 0 ]; then\n" +
                "    return 0\n" +
                "  fi\n" +
                "  " + ENSURE_BOUND_SH + "\n" +
                "  echo \"$now_s\" > " + BOUND_TS + "\n" +
                "}\n" +
                "open_app() {\n" +
                "  cmp=$(cmd package resolve-activity --brief \"$1\" 2>/dev/null | tail -n 1)\n" +
                "  case \"$cmp\" in\n" +
                "    */*) am start -n \"$cmp\" >/dev/null 2>&1 ;;\n" +
                "    *) monkey -p \"$1\" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 ;;\n" +
                "  esac\n" +
                "}\n" +
                "is_unlocked() {\n" +
                "  dumpsys power 2>/dev/null | grep -q 'mWakefulness=Awake' || return 1\n" +
                "  dumpsys window policy 2>/dev/null | grep -qE 'isStatusBarKeyguard=true|mShowingLockscreen=true|mDreamingLockscreen=true' && return 1\n" +
                "  return 0\n" +
                "}\n" +
                "fire_g() {\n" +
                "  g=\"$1\"\n" +
                "  . " + CFG_PATH + " 2>/dev/null\n" +
                "  eval \"cmd=\\$CMD_${g}\"\n" +
                "  [ -n \"$cmd\" ] && (eval \"$cmd\") </dev/null >/dev/null 2>&1 &\n" +
                "}\n" +
                "cancel_timer() {\n" +
                "  if [ -f " + TIMER_PID + " ]; then\n" +
                "    tp=$(cat " + TIMER_PID + " 2>/dev/null)\n" +
                "    [ -n \"$tp\" ] && kill \"$tp\" 2>/dev/null\n" +
                "    rm -f " + TIMER_PID + "\n" +
                "  fi\n" +
                "}\n" +
                "process_stream() {\n" +
                "  LAST_REL=0; ALREADY_SEEN=0; LAST_DIRECT=0; COUNT=0\n" +
                "  while IFS= read -r line; do\n" +
                "    [ -z \"$PAT\" ] && continue\n" +
                "    case \"$line\" in *\"$PAT\"*) ;; *) continue ;; esac\n" +
                "    . " + CFG_PATH + " 2>/dev/null\n" +
                "    hdr=${line%%'):'*}\n" +
                "    uid=${hdr##*'('}\n" +
                "    uid=${uid%%:*}\n" +
                "    while [ \"${uid# }\" != \"$uid\" ]; do uid=${uid# }; done\n" +
                "    while [ \"${uid% }\" != \"$uid\" ]; do uid=${uid% }; done\n" +
                "    [ \"$uid\" = \"1000\" ] || [ \"$uid\" = \"system\" ] || continue\n" +
                "    case \"$line\" in\n" +
                "      *ACTION_UP*)\n" +
                "        case \"$line\" in *eventTime=*downTime=*|*downTime=*eventTime=*) ;; *) continue ;; esac\n" +
                "        tmp=${line#*eventTime=}; rel_ns=${tmp%%[!0-9]*}\n" +
                "        tmp=${line#*downTime=};  prs_ns=${tmp%%[!0-9]*}\n" +
                "        [ -n \"$rel_ns\" ] && [ -n \"$prs_ns\" ] || continue\n" +
                "        rel_ms=${rel_ns%??????}; [ -z \"$rel_ms\" ] && rel_ms=0\n" +
                "        prs_ms=${prs_ns%??????}; [ -z \"$prs_ms\" ] && prs_ms=0\n" +
                "        while [ ${#rel_ms} -gt 8 ]; do rel_ms=${rel_ms#?}; done\n" +
                "        while [ ${#prs_ms} -gt 8 ]; do prs_ms=${prs_ms#?}; done\n" +
                "        while [ \"${rel_ms#0}\" != \"$rel_ms\" ]; do rel_ms=${rel_ms#0}; done\n" +
                "        while [ \"${prs_ms#0}\" != \"$prs_ms\" ]; do prs_ms=${prs_ms#0}; done\n" +
                "        [ -z \"$rel_ms\" ] && rel_ms=0\n" +
                "        [ -z \"$prs_ms\" ] && prs_ms=0\n" +
                "        [ \"$rel_ms\" = \"$ALREADY_SEEN\" ] && continue\n" +
                "        ALREADY_SEEN=\"$rel_ms\"\n" +
                "        prev=\"$LAST_REL\"; LAST_REL=\"$rel_ms\"\n" +
                "        dur=$((rel_ms - prs_ms)); [ \"$dur\" -lt 0 ] && dur=$((dur + 100000000))\n" +
                "        timer_active=0\n" +
                "        [ -f " + TIMER_PID + " ] && timer_active=1\n" +
                "        cancel_timer\n" +
                "        if [ \"$dur\" -ge 500 ]; then\n" +
                "          COUNT=0; fire_g long; continue\n" +
                "        fi\n" +
                "        [ \"$timer_active\" = \"0\" ] && COUNT=0\n" +
                "        gap=$((prs_ms - prev)); [ \"$gap\" -lt 0 ] && gap=$((gap + 100000000))\n" +
                "        if [ \"$COUNT\" -gt 0 ] && [ \"$gap\" -gt 600 ]; then\n" +
                "          case \"$COUNT\" in 1) fire_g single ;; 2) fire_g double ;; *) fire_g triple ;; esac\n" +
                "          COUNT=1\n" +
                "        elif [ \"$COUNT\" -gt 0 ]; then\n" +
                "          COUNT=$((COUNT + 1)); [ \"$COUNT\" -gt 3 ] && COUNT=3\n" +
                "        else\n" +
                "          COUNT=1\n" +
                "        fi\n" +
                "        longer=0\n" +
                "        if [ \"$COUNT\" -eq 1 ] && { [ \"$HAS_double\" = \"1\" ] || [ \"$HAS_triple\" = \"1\" ]; }; then longer=1; fi\n" +
                "        if [ \"$COUNT\" -eq 2 ] && [ \"$HAS_triple\" = \"1\" ]; then longer=1; fi\n" +
                "        if [ \"$longer\" = \"1\" ]; then\n" +
                "          n=\"$COUNT\"\n" +
                "          (sleep 0.7; rm -f " + TIMER_PID + "; case \"$n\" in 1) fire_g single ;; 2) fire_g double ;; *) fire_g triple ;; esac) </dev/null >/dev/null 2>&1 &\n" +
                "          echo $! > " + TIMER_PID + "\n" +
                "        else\n" +
                "          n=\"$COUNT\"; COUNT=0\n" +
                "          case \"$n\" in 1) fire_g single ;; 2) fire_g double ;; *) fire_g triple ;; esac\n" +
                "        fi\n" +
                "        ;;\n" +
                "      *)\n" +
                "        case \"$PAT\" in KEYCODE_*) continue ;; esac\n" +
                "        now=$(date +%s 2>/dev/null); [ -z \"$now\" ] && now=0\n" +
                "        [ \"$now\" = \"$LAST_DIRECT\" ] && continue\n" +
                "        LAST_DIRECT=\"$now\"\n" +
                "        case \"$PAT\" in\n" +
                "          *[Ll][Oo][Nn][Gg]*) [ \"$HAS_long\" = \"1\" ] && fire_g long || fire_g single ;;\n" +
                "          *) [ \"$HAS_single\" = \"1\" ] && fire_g single || fire_g long ;;\n" +
                "        esac\n" +
                "        ;;\n" +
                "    esac\n" +
                "  done\n" +
                "}\n" +
                "TIER=2\n" +
                "while true; do\n" +
                "  . " + CFG_PATH + " 2>/dev/null\n" +
                "  START_S=$(date +%s 2>/dev/null); [ -z \"$START_S\" ] && START_S=0\n" +
                "  {\n" +
                "    if [ \"$TIER\" -ge 2 ] && [ -n \"$FILTER_EXPR\" ]; then\n" +
                "      sh -c 'echo $$ > " + LOGCAT_PID + "; exec \"$@\" 2>/dev/null' _ logcat -v brief -v uid -T 1 -b main,system,events --uid=1000 -e \"$FILTER_EXPR\"\n" +
                "    elif [ \"$TIER\" -ge 2 ]; then\n" +
                "      sh -c 'echo $$ > " + LOGCAT_PID + "; exec \"$@\" 2>/dev/null' _ logcat -v brief -v uid -T 1 -b main,system,events --uid=1000\n" +
                "    elif [ \"$TIER\" -ge 1 ] && [ -n \"$FILTER_EXPR\" ]; then\n" +
                "      sh -c 'echo $$ > " + LOGCAT_PID + "; exec \"$@\" 2>/dev/null' _ logcat -v brief -v uid -T 1 -b main,system,events -e \"$FILTER_EXPR\"\n" +
                "    else\n" +
                "      sh -c 'echo $$ > " + LOGCAT_PID + "; exec \"$@\" 2>/dev/null' _ logcat -v brief -v uid -T 1 -b main,system,events\n" +
                "    fi\n" +
                "  } | process_stream\n" +
                "  lp=$(cat " + LOGCAT_PID + " 2>/dev/null)\n" +
                "  [ -n \"$lp\" ] && kill -9 \"$lp\" 2>/dev/null\n" +
                "  END_S=$(date +%s 2>/dev/null); [ -z \"$END_S\" ] && END_S=0\n" +
                "  ELAPSED=$((END_S - START_S))\n" +
                "  if [ \"$ELAPSED\" -lt 3 ] && [ \"$TIER\" -gt 0 ]; then TIER=$((TIER - 1)); fi\n" +
                "  sleep 1\n" +
                "done\n";
    }

    /** Atomically updates /data/local/tmp/skm_config.sh (restarts daemon if key pattern changed so logcat -e updates). */
    static void syncConfig(Context c, boolean force) {
        if (!granted()) return;
        String pat = Prefs.pattern(c);
        if (ListenService.usingShizukuLog && !pat.equals(lastSyncedPattern)) {
            startDaemon(c);
            return;
        }
        String cfg = buildConfigScript(c);
        if (!force && cfg.equals(lastSyncedConfig)) return;
        lastSyncedConfig = cfg;
        lastSyncedPattern = pat;
        String writeCmd = "printf '%s' " + shQuote(cfg) + " > " + CFG_PATH + ".tmp && mv " + CFG_PATH + ".tmp " + CFG_PATH;
        runDaemonCtrl(writeCmd);
    }

    /** Starts (or cleanly restarts) the detached uid 2000 key-watcher daemon. */
    static boolean startDaemon(Context c) {
        if (!granted()) return false;
        String pat = Prefs.pattern(c);
        if (pat.isEmpty()) return false;
        String cfg = buildConfigScript(c);
        lastSyncedConfig = cfg;
        lastSyncedPattern = pat;
        String daemonScript = buildDaemonScript();
        String launcher =
                "for pid in $(cat " + TIMER_PID + " " + LOGCAT_PID + " " + DAEMON_PID + " 2>/dev/null); do kill -9 \"$pid\" 2>/dev/null; done\n" +
                "rm -f " + TIMER_PID + " " + LOGCAT_PID + " " + DAEMON_PID + " " + BOUND_TS + " 2>/dev/null\n" +
                "printf '%s' " + shQuote(cfg) + " > " + CFG_PATH + "\n" +
                "printf '%s' " + shQuote(daemonScript) + " > " + DAEMON_SH + "\n" +
                "if command -v setsid >/dev/null 2>&1; then\n" +
                "  setsid sh " + DAEMON_SH + " </dev/null >/dev/null 2>&1 &\n" +
                "else\n" +
                "  nohup sh " + DAEMON_SH + " </dev/null >/dev/null 2>&1 &\n" +
                "fi\n" +
                "sleep 0.15\n";
        runDaemonCtrl(launcher);
        return true;
    }

    /** Stops the persistent uid 2000 daemon and its logcat child cleanly. */
    static void stopDaemon() {
        if (!granted()) return;
        String cmd =
                "for pid in $(cat " + TIMER_PID + " " + LOGCAT_PID + " " + DAEMON_PID + " 2>/dev/null); do kill -9 \"$pid\" 2>/dev/null; done; " +
                "rm -f " + TIMER_PID + " " + LOGCAT_PID + " " + DAEMON_PID + " 2>/dev/null";
        runDaemonCtrl(cmd);
    }

    /** Returns a compact one-line status of the uid 2000 daemon for Diagnostic.geminiProbe(). */
    static String daemonStatus() {
        if (!granted()) return "shizuku=not_granted";
        Process p = null;
        try {
            String cmd =
                    "dp=$(cat " + DAEMON_PID + " 2>/dev/null); lp=$(cat " + LOGCAT_PID + " 2>/dev/null); " +
                    "ds=stopped; [ -n \"$dp\" ] && kill -0 \"$dp\" 2>/dev/null && ds=\"alive(pid=$dp)\"; " +
                    "ls=stopped; [ -n \"$lp\" ] && kill -0 \"$lp\" 2>/dev/null && ls=\"alive(pid=$lp)\"; " +
                    ". " + CFG_PATH + " 2>/dev/null; " +
                    "echo \"daemon=$ds logcat=$ls pat=$PAT has=s:$HAS_single,d:$HAS_double,t:$HAS_triple,l:$HAS_long\"";
            p = invokeNewProcess(new String[]{"sh", "-c", cmd});
            if (p == null) return "shizuku=null_process";
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = r.readLine();
                return line != null ? line : "empty";
            }
        } catch (Throwable t) {
            return "error=" + t.getClass().getSimpleName();
        } finally {
            if (p != null) p.destroy();
        }
    }

    private static void runDaemonCtrl(String script) {
        DAEMON_EXEC.execute(() -> {
            Process p = null;
            try {
                p = invokeNewProcess(new String[]{"sh", "-c", script});
                if (p != null) p.waitFor();
            } catch (Throwable ignore) {
                // Keep daemon control resilient
            } finally {
                if (p != null) p.destroy();
            }
        });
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
