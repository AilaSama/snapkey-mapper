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
        // Guard against mksh nested double-quote expansion pitfalls
        assertFalse(script.contains("\"${uid#\""));
        assertFalse(script.contains("\"${rel_ms#\""));
    }
}
