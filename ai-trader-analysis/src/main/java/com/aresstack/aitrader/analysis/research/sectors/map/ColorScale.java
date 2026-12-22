package com.aresstack.aitrader.analysis.research.sectors.map;

import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Colour of a return: symmetric around zero, saturating at {@code max} percent in both
 * directions. A missing return has its own grey and is drawn hatched by the view, so it can never
 * be mistaken for zero. Colours are 0xRRGGBB integers, free of any UI type.
 */
public record ColorScale(Palette palette, double max) {
    /** Grey of tiles without a return; different from the neutral colour of zero. */
    public static final int MISSING = 0x6B7280;

    /** The standard red and green, and an alternative that red-green colour blindness can tell apart. */
    public enum Palette {
        RED_GREEN("Rot/Grün", 0xD63C46, 0x3B4252, 0x2FA862),
        ORANGE_BLUE("Orange/Blau", 0xE08214, 0x3B4252, 0x2F7FD6);

        private final String label;
        private final int negative;
        private final int neutral;
        private final int positive;

        Palette(String label, int negative, int neutral, int positive) {
            this.label = label;
            this.negative = negative;
            this.neutral = neutral;
            this.positive = positive;
        }

        public String label() {
            return label;
        }
    }

    public ColorScale {
        if (!(max > 0)) throw new IllegalArgumentException("max must be positive");
    }

    /** Scale limits that fit the usual size of moves per period: 3, 6 and 10 percent. */
    public static ColorScale of(Palette palette, ReturnPeriod period) {
        return new ColorScale(palette, switch (period) {
            case DAY -> 3;
            case WEEK -> 6;
            case MONTH -> 10;
        });
    }

    /** Colour for a return in percent; null gives {@link #MISSING}. */
    public int color(BigDecimal percent) {
        if (percent == null) return MISSING;
        double share = Math.max(-1, Math.min(1, percent.doubleValue() / max));
        int target = share < 0 ? palette.negative : palette.positive;
        return mix(palette.neutral, target, Math.abs(share));
    }

    /** One legend step: the return it stands for and its colour. */
    public record Step(double percent, int color) { }

    /** Seven steps from {@code -max} over zero to {@code +max}. */
    public List<Step> legend() {
        List<Step> steps = new ArrayList<>();
        for (int i = -3; i <= 3; i++) {
            double percent = max * i / 3;
            steps.add(new Step(percent, color(BigDecimal.valueOf(percent))));
        }
        return steps;
    }

    private static int mix(int from, int to, double share) {
        int r = channel(from >> 16, to >> 16, share);
        int g = channel(from >> 8, to >> 8, share);
        int b = channel(from, to, share);
        return r << 16 | g << 8 | b;
    }

    private static int channel(int from, int to, double share) {
        int a = from & 0xFF;
        int b = to & 0xFF;
        return (int) Math.round(a + (b - a) * share);
    }
}
