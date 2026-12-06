package dev.essence.core.bossbar;

import org.bukkit.ChatColor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BossBarTextTest {

    private static final String S = String.valueOf(ChatColor.COLOR_CHAR);

    private static String plain(final String rendered) {
        return rendered.replaceAll(S + "[0-9a-fx]", "");
    }

    @Test
    public void everyPresetParses() {
        final List<String> presets = BossBarText.presets();
        assertFalse(presets.isEmpty());
        for (final String preset : presets) {
            assertNotNull(BossBarText.parseGradient(preset), "preset did not parse: " + preset);
            assertNotNull(BossBarText.parseGradient(preset.toUpperCase()), "preset is case sensitive: " + preset);
        }
    }

    @Test
    public void customStopsParse() {
        final BossBarText.Gradient gradient = BossBarText.parseGradient("#ff0000:#00ff00");

        assertNotNull(gradient);
        assertEquals(2, gradient.getStops().length);
        assertEquals(0xff0000, gradient.getStops()[0]);
        assertEquals(0x00ff00, gradient.getStops()[1]);
    }

    @Test
    public void badSpecsAreRejected() {
        assertNull(BossBarText.parseGradient(null));
        assertNull(BossBarText.parseGradient(""));
        assertNull(BossBarText.parseGradient("nonsense"));
        assertNull(BossBarText.parseGradient("#ff0000"), "one stop is not a gradient");
        assertNull(BossBarText.parseGradient("#ff0000:nothex"));
        assertNull(BossBarText.parseGradient("ff0000:00ff00"), "stops need the leading #");
    }

    @Test
    public void rainbowIsRecognisedButIsNotAGradient() {
        assertTrue(BossBarText.isRainbow("rainbow"));
        assertTrue(BossBarText.isRainbow("RAINBOW"));
        assertFalse(BossBarText.isRainbow("fire"));
        assertNull(BossBarText.parseGradient("rainbow"));
    }

    @Test
    public void renderingKeepsTheTextAndAddsColourCodes() {
        final String rendered = BossBarText.render("Hello", BossBarText.parseGradient("fire"), true);

        assertEquals("Hello", plain(rendered));
        assertTrue(rendered.contains(S + "x"), "hex rendering should emit a hex colour code");
    }

    @Test
    public void legacyRenderingOnlyUsesTheSixteenColourCodes() {
        final String rendered = BossBarText.render("Hello", BossBarText.parseGradient("#123456:#abcdef"), false);

        assertEquals("Hello", plain(rendered));
        assertFalse(rendered.contains(S + "x"), "legacy rendering must not emit hex codes");
        assertTrue(rendered.matches("(" + S + "[0-9a-f].){5}"), "unexpected legacy output: " + rendered);
    }

    @Test
    public void aGradientWithoutHexStillColoursEveryCharacter() {
        final String rendered = BossBarText.render("AB", BossBarText.parseGradient("#000000:#ffffff"), false);

        assertEquals(2, rendered.split(S, -1).length - 1, "one colour code per character");
    }

    @Test
    public void noGradientLeavesTheTextAlone() {
        assertEquals("Hello", BossBarText.render("Hello", null, true));
    }

    @Test
    public void theFirstAndLastCharactersGetTheFirstAndLastStops() {
        final BossBarText.Gradient gradient = BossBarText.parseGradient("#ff0000:#0000ff");

        assertEquals(0xff0000, gradient.colourAt(0.0));
        assertEquals(0x0000ff, gradient.colourAt(1.0));
    }

    @Test
    public void rainbowMovesWithTheOffset() {
        final String first = BossBarText.renderRainbow("Hello", 0.0, true);
        final String second = BossBarText.renderRainbow("Hello", 0.25, true);

        assertEquals("Hello", plain(first));
        assertEquals("Hello", plain(second));
        assertNotEquals(first, second);
    }

    @Test
    public void typedColourCodesAreStripped() {
        assertEquals("Hello", BossBarText.sanitize(S + "cHello"));
        assertEquals("Hi", BossBarText.sanitize(S + "x" + S + "f" + S + "f" + S + "0" + S + "0" + S + "0" + S + "0" + "Hi"));
    }

    @Test
    public void longTextIsTrimmed() {
        final StringBuilder longText = new StringBuilder();
        for (int i = 0; i < BossBarText.MAX_LENGTH + 20; i++) {
            longText.append('a');
        }

        assertEquals(BossBarText.MAX_LENGTH, BossBarText.sanitize(longText.toString()).length());
    }
}
