package io.github.damienllado.snapkeymapper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ActionsTest {
    @Test
    public void minutesOfATimedLink() {
        assertEquals(0, Actions.minutes("snapkey:silent"));
        assertEquals(0, Actions.minutes("snapkey:torch"));
        assertEquals(1, Actions.minutes("snapkey:silent?for=1"));
        assertEquals(60, Actions.minutes("snapkey:silent?for=60"));
        assertEquals(1440, Actions.minutes("snapkey:silent?for=1440"));
        for (String bad : new String[]{"", "0", "007", "1441", "99999", "abc", "-5", "1.5", "60&x=1", "[MINUTES]"}) {
            assertEquals(bad, -1, Actions.minutes("snapkey:silent?for=" + bad));
        }
    }

    @Test
    public void onlyActionsOfThisVersionAreKnown() {
        for (String name : new String[]{"torch", "ringer", "play-pause", "next", "previous", "ring", "vibrate", "silent", "ring-vibrate", "unlocked-only", "gemini", "gemini-voice", "silent?for=45"}) {
            assertTrue(name, Actions.known("snapkey:" + name));
        }
        assertTrue(Actions.opensUi("snapkey:gemini"));
        assertTrue(Actions.opensUi("snapkey:gemini-voice"));
        assertFalse(Actions.opensUi("snapkey:torch"));
        assertFalse(Actions.opensUi("snapkey:unlocked-only"));
        for (String link : new String[]{"snapkey:", "snapkey:menu", "snapkey:silent?for=0", "snapkey:vibrate?for=10", "snapkey:ring?for=10", "snapkey:silent?x", "https://example.com", "snapkeymapper://add?v=1&r=actions-torch"}) {
            assertFalse(link, Actions.known(link));
        }
    }

    @Test
    public void logcatFilterEscapingAndTiers() {
        assertEquals("KEYCODE_ACTION_BUTTON_CLICK", ShizukuHelper.escapeLogcatRegex("KEYCODE_ACTION_BUTTON_CLICK"));
        assertEquals("PowerKey:onLongPress", ShizukuHelper.escapeLogcatRegex("PowerKey:onLongPress"));
        assertEquals("a\\.b\\+c\\(d\\)\\[1\\]", ShizukuHelper.escapeLogcatRegex("a.b+c(d)[1]"));

        java.util.List<String> tier2 = java.util.Arrays.asList(
                ShizukuHelper.buildLogcatCommand("KEYCODE_ACTION_BUTTON_CLICK", "io.github.damienllado.snapkeymapper", 2));
        assertTrue(tier2.contains("--uid=1000"));
        assertTrue(tier2.contains("-e"));
        assertTrue(tier2.contains("KEYCODE_ACTION_BUTTON_CLICK|io\\.github\\.damienllado\\.snapkeymapper.*[Bb]ackground [Aa]ctivity"));

        java.util.List<String> tier1 = java.util.Arrays.asList(
                ShizukuHelper.buildLogcatCommand("PowerKey:onLongPress", null, 1));
        assertFalse(tier1.contains("--uid=1000"));
        assertTrue(tier1.contains("-e"));
        assertTrue(tier1.contains("PowerKey:onLongPress"));

        java.util.List<String> headerPat = java.util.Arrays.asList(
                ShizukuHelper.buildLogcatCommand("D/KEYLOG(1000): foo", null, 2));
        assertTrue(headerPat.contains("--uid=1000"));
        assertFalse(headerPat.contains("-e"));

        java.util.List<String> tier0 = java.util.Arrays.asList(
                ShizukuHelper.buildLogcatCommand("KEYCODE_ACTION_BUTTON_CLICK", "pkg", 0));
        assertFalse(tier0.contains("--uid=1000"));
        assertFalse(tier0.contains("-e"));
    }

    @Test
    public void shizukuDaemonScriptAndQuotingAreSafe() {
        assertEquals("''", ShizukuHelper.shQuote(null));
        assertEquals("'hello world'", ShizukuHelper.shQuote("hello world"));
        assertEquals("'it'\\''s $HOME `id`'", ShizukuHelper.shQuote("it's $HOME `id`"));

        String script = ShizukuHelper.buildDaemonScript();
        assertTrue(script.contains("trap '' HUP"));
        assertTrue(script.contains("exec </dev/null >/dev/null 2>&1"));
        assertTrue(script.contains("--uid=1000 -e \"$FILTER_EXPR\""));
        assertTrue(script.contains("sh -c 'echo $$ > /data/local/tmp/skm_logcat.pid; exec \"$@\" 2>/dev/null'"));
        assertTrue(script.contains("timer_active=0"));
        // Guard against mksh nested double-quote expansion and extended-glob *( pitfalls
        assertFalse(script.contains("\"${uid#\""));
        assertFalse(script.contains("\"${rel_ms#\""));
        assertFalse(script.contains("${hdr##*(}"));
    }

    @Test
    public void shizukuDaemonRunsCleanlyUnderRealMksh() throws Exception {
        java.io.File mksh = new java.io.File("/bin/mksh");
        if (!mksh.exists()) mksh = new java.io.File("/usr/bin/mksh");
        if (!mksh.exists()) return; // skipped on Windows dev hosts without mksh; always enforced in Linux CI

        java.nio.file.Path tmp = java.nio.file.Files.createTempDirectory("skm-mksh-test");
        String dir = tmp.toAbsolutePath().toString();
        String fullScript = ShizukuHelper.buildDaemonScript();
        java.nio.file.Path daemonFile = tmp.resolve("skm_daemon.sh");
        java.nio.file.Files.write(daemonFile, fullScript.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        // 1. Strict syntax check of the exact production script under real mksh
        Process syntax = new ProcessBuilder(mksh.getPath(), "-n", daemonFile.toString()).redirectErrorStream(true).start();
        String syntaxOut = new String(syntax.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("mksh -n failed: " + syntaxOut, 0, syntax.waitFor());

        // 2. End-to-end simulation of ACTION_UP (single, dedup, double, long, spoofed uid) + ColorOS single-line pattern
        String funcsOnly = fullScript
                .substring(0, fullScript.indexOf("\nTIER=2\n"))
                .replace("exec </dev/null >/dev/null 2>&1\n", "")
                .replace("/data/local/tmp", dir);
        java.nio.file.Path fired = tmp.resolve("fired.log");
        java.nio.file.Path cfg = tmp.resolve("skm_config.sh");
        String cfg1 = "PAT='KEYCODE_ACTION_BUTTON_CLICK'\n" +
                "FILTER_EXPR='KEYCODE_ACTION_BUTTON_CLICK'\n" +
                "HAS_single=1\nCMD_single=" + ShizukuHelper.shQuote("echo SINGLE >> " + fired) + "\n" +
                "HAS_double=1\nCMD_double=" + ShizukuHelper.shQuote("echo DOUBLE >> " + fired) + "\n" +
                "HAS_triple=0\nCMD_triple=''\n" +
                "HAS_long=1\nCMD_long=" + ShizukuHelper.shQuote("echo LONG >> " + fired) + "\n";
        java.nio.file.Files.write(cfg, cfg1.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        String driver = funcsOnly + "\n. " + ShizukuHelper.shQuote(cfg.toString()) + "\n" +
                "{\n" +
                "  echo 'I/InputDispatcher(10470: 9999): notifyKey - eventTime=213479100000000, action=ACTION_UP, keyCode=KEYCODE_ACTION_BUTTON_CLICK, downTime=213479000000000'\n" +
                "  echo 'I/InputDispatcher( 1000: 1980): notifyKey - eventTime=213479508551000, action=ACTION_UP, keyCode=KEYCODE_ACTION_BUTTON_CLICK, downTime=213479400000000'\n" +
                "  echo 'I/InputDispatcher( 1000: 1980): notifyKey - eventTime=213479508551000, action=ACTION_UP, keyCode=KEYCODE_ACTION_BUTTON_CLICK, downTime=213479400000000'\n" +
                "  sleep 0.9\n" +
                "  echo 'I/InputDispatcher( 1000: 1980): notifyKey - eventTime=213481100000000, action=ACTION_UP, keyCode=KEYCODE_ACTION_BUTTON_CLICK, downTime=213481000000000'\n" +
                "  echo 'I/InputDispatcher( 1000: 1980): notifyKey - eventTime=213481350000000, action=ACTION_UP, keyCode=KEYCODE_ACTION_BUTTON_CLICK, downTime=213481250000000'\n" +
                "  sleep 0.2\n" +
                "  echo 'I/InputDispatcher( 1000: 1980): notifyKey - eventTime=213485700000000, action=ACTION_UP, keyCode=KEYCODE_ACTION_BUTTON_CLICK, downTime=213485000000000'\n" +
                "  sleep 0.2\n" +
                "} | process_stream\n" +
                "sleep 0.3\n";
        Process sim = new ProcessBuilder(mksh.getPath(), "-c", driver).redirectErrorStream(true).start();
        String simOut = new String(sim.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("mksh simulation failed: " + simOut, 0, sim.waitFor());
        java.util.List<String> events = java.nio.file.Files.readAllLines(fired, java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(java.util.Arrays.asList("SINGLE", "DOUBLE", "LONG"), events);

        // 3. Direct ColorOS single-line pattern (PowerKey:onLongPress with uid "system")
        java.nio.file.Files.deleteIfExists(fired);
        String cfg2 = "PAT='PowerKey:onLongPress'\n" +
                "FILTER_EXPR='PowerKey:onLongPress'\n" +
                "HAS_single=0\nCMD_single=''\nHAS_double=0\nCMD_double=''\nHAS_triple=0\nCMD_triple=''\n" +
                "HAS_long=1\nCMD_long=" + ShizukuHelper.shQuote("echo COLOROS_LONG >> " + fired) + "\n";
        java.nio.file.Files.write(cfg, cfg2.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String driver2 = funcsOnly + "\n. " + ShizukuHelper.shQuote(cfg.toString()) + "\n" +
                "echo 'D/KEYLOG_SinglePowerKeyMonitor(system: 1980): PowerKey:onLongPress' | process_stream\n" +
                "sleep 0.3\n";
        Process sim2 = new ProcessBuilder(mksh.getPath(), "-c", driver2).redirectErrorStream(true).start();
        String sim2Out = new String(sim2.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("mksh direct simulation failed: " + sim2Out, 0, sim2.waitFor());
        java.util.List<String> events2 = java.nio.file.Files.readAllLines(fired, java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(java.util.Collections.singletonList("COLOROS_LONG"), events2);
    }
}
