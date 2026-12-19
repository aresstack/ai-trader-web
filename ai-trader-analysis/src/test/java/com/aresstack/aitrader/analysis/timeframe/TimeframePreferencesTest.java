package com.aresstack.aitrader.analysis.timeframe;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TimeframePreferencesTest {
    @Test void defaultsAreTheBuiltInLadderInItsColours() {
        TimeframePreferences defaults = TimeframePreferences.defaults();
        assertTrue(defaults.isDefault());
        assertEquals(Timeframe.longestFirst(), defaults.enabledLongestFirst());
        for (Timeframe timeframe : Timeframe.values()) assertEquals(timeframe.colour(), defaults.colour(timeframe));
    }

    @Test void switchingAndRecolouringKeepOrderAndFallBackToDefaults() {
        TimeframePreferences custom = TimeframePreferences.defaults()
                .withEnabled(Timeframe.FOUR_YEARS, false)
                .withEnabled(Timeframe.ONE_AND_HALF_WEEKS, false)
                .withColour(Timeframe.ONE_DAY, "ff0000")
                .withColour(Timeframe.ONE_YEAR, "#123ABC");
        assertFalse(custom.isDefault());
        assertFalse(custom.enabled(Timeframe.FOUR_YEARS));
        assertEquals(List.of(Timeframe.EIGHT_YEARS, Timeframe.TWO_YEARS, Timeframe.ONE_YEAR, Timeframe.SIX_MONTHS, Timeframe.THREE_MONTHS,
                Timeframe.SIX_WEEKS, Timeframe.THREE_WEEKS, Timeframe.ONE_DAY), custom.enabledLongestFirst(), "legend order survives");
        assertEquals("#FF0000", custom.colour(Timeframe.ONE_DAY), "a bare hex gets its hash");
        assertEquals("#123ABC", custom.colour(Timeframe.ONE_YEAR));
        assertEquals(Timeframe.SIX_MONTHS.colour(), custom.colour(Timeframe.SIX_MONTHS), "untouched timeframes keep their colour");
        TimeframePreferences restored = custom.withColour(Timeframe.ONE_DAY, "").withEnabled(Timeframe.FOUR_YEARS, true);
        assertEquals(Timeframe.ONE_DAY.colour(), restored.colour(Timeframe.ONE_DAY));
        assertTrue(restored.enabled(Timeframe.FOUR_YEARS));
        assertEquals(1, restored.colours().size(), "a colour equal to the default is not stored");
        TimeframePreferences sameAsDefault = TimeframePreferences.defaults().withColour(Timeframe.ONE_DAY, Timeframe.ONE_DAY.colour().toLowerCase());
        assertTrue(sameAsDefault.isDefault());
        assertEquals(EnumSet.of(Timeframe.ONE_DAY), new TimeframePreferences(EnumSet.of(Timeframe.ONE_DAY), Map.of()).enabled());
    }
}
