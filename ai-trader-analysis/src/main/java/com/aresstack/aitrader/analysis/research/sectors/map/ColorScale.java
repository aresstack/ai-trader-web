package com.aresstack.aitrader.analysis.research.sectors.map;

import com.aresstack.aitrader.analysis.research.sectors.Period;

import java.util.ArrayList;
import java.util.List;

/**
 * The colour of a change: symmetric around zero, full at {@code max} percent in both directions. An unknown change has a
 * grey of its own, so nobody takes it for zero. Colours are 0xRRGGBB, free of any UI type.
 */
public record ColorScale(Palette palette, double max, boolean dark) {
    /** The usual red and green, and two colours that people with a red-green deficiency can tell apart. */
    public enum Palette {
        RED_GREEN("Rot und Grün", 0xD63C46, 0x2FA862, 0xD9434C, 0x2B9C5A),
        ORANGE_BLUE("Orange und Blau", 0xE08214, 0x2F7FD6, 0xE08214, 0x2F7FD6);

        private final String label;
        private final int downDark, upDark, downLight, upLight;

        Palette(String label, int downDark, int upDark, int downLight, int upLight) {
            this.label = label;
            this.downDark = downDark;
            this.upDark = upDark;
            this.downLight = downLight;
            this.upLight = upLight;
        }

        public String label() {
            return label;
        }
    }

    private static final int NEUTRAL_DARK = 0x3B4252, NEUTRAL_LIGHT = 0xD3D8DF, UNKNOWN_DARK = 0x565C68, UNKNOWN_LIGHT = 0xBCC2CB;

    public ColorScale {
        if (!(max > 0)) throw new IllegalArgumentException("max must be positive");
    }

    /** Full colour at what is a large move for the period: 3, 6, 10 and 18 percent. */
    public static ColorScale of(Palette palette, Period period, boolean dark) {
        return new ColorScale(palette, switch (period) {
            case DAY -> 3;
            case WEEK -> 6;
            case MONTH -> 10;
            case QUARTER -> 18;
        }, dark);
    }

    /** @param percent NaN for unknown */
    public int color(double percent) {
        if (Double.isNaN(percent)) return dark ? UNKNOWN_DARK : UNKNOWN_LIGHT;
        double share = Math.max(-1, Math.min(1, percent / max));
        int target = share < 0 ? dark ? palette.downDark : palette.downLight : dark ? palette.upDark : palette.upLight;
        return mix(dark ? NEUTRAL_DARK : NEUTRAL_LIGHT, target, Math.abs(share));
    }

    /** Whether a text on this colour is read better in black than in white. */
    public static boolean bright(int color) {
        double light = 0.2126 * linear(color >> 16) + 0.7152 * linear(color >> 8) + 0.0722 * linear(color);
        // The contrast against black is higher from here on (WCAG).
        return light > 0.30;
    }

    private static double linear(int channel) {
        double value = (channel & 0xFF) / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    /** One step of the legend: the change it stands for and its colour. */
    public record Step(double percent, int color) {
    }

    /** Evenly spread from {@code -max} over zero to {@code max}. */
    public List<Step> legend(int steps) {
        List<Step> result = new ArrayList<>();
        for (int i = 0; i < steps; i++) {
            double percent = -max + 2 * max * i / (steps - 1);
            result.add(new Step(percent, color(percent)));
        }
        return result;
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
