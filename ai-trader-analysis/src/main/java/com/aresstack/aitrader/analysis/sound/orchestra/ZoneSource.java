package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.reference.PriceZone;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The threshold voice: the price reaches a support or a resistance. Two knocks say that the level is
 * touched; they do not claim that it holds. A turning candle at the level is a figure of knocks, the one
 * place where a candle pattern is heard, because alone it has no proven meaning. A close beyond the level
 * is a third knock that falls or rises away.
 */
final class ZoneSource implements EventSource {
    /** The price counts as at the level this share of it before the band's edge. */
    static final double NEAR = 0.001;
    /** A level last turned at longer ago than this knocks lower: long levels sound low. */
    static final Duration LONG = Duration.ofDays(120);

    private String inside;
    private PriceZone zone;
    private boolean turned;
    private double before = Double.NaN;

    @Override public String id() {
        return "zone";
    }

    @Override public String text() {
        return "Unterstützung oder Widerstand wird erreicht (Holzblock)";
    }

    @Override public void reset() {
        before = Double.NaN;
        inside = null;
        zone = null;
        turned = false;
    }

    @Override public List<MarketEvent> next(MarketScene scene) {
        List<MarketEvent> events = new ArrayList<>();
        double price = scene.price();
        PriceZone reached = null;
        for (PriceZone each : scene.zones()) {
            if (price >= each.low() * (1 - NEAR) && price <= each.high() * (1 + NEAR)) reached = each;
        }
        if (reached != null) {
            String key = "zone:" + reached.kind() + Math.round(reached.middle() * 100);
            if (!key.equals(inside)) {
                inside = key;
                zone = reached;
                turned = false;
                Sentence knocks = knocks(scene, reached, 0);
                if (scene.carried()) knocks = knocks.with(body());
                events.add(new MarketEvent(key, approach(reached), 50, knocks, true));
            } else if (!turned && turning(scene, reached)) {
                turned = true;
                boolean up = reached.kind() == PriceZone.Kind.SUPPORT;
                int base = pitch(scene, reached);
                List<Tone> figure = new ArrayList<>();
                // Flinches the way it came and springs back.
                int[] notes = up ? new int[]{base - 5, base, base + 7} : new int[]{base + 5, base, base - 7};
                for (int i = 0; i < notes.length; i++) figure.add(new Tone(Track.THRESHOLD, i * 120, notes[i], 78 + 8 * i, 250));
                events.add(new MarketEvent(key + ":turn", up ? Direction.UP : Direction.DOWN, 55,
                        new Sentence("turning candle at the level", figure), true));
            }
        } else if (inside != null) {
            boolean support = zone.kind() == PriceZone.Kind.SUPPORT;
            if (support ? price < zone.low() : price > zone.high()) events.add(broken(scene, zone, inside));
            inside = null;
            zone = null;
        } else if (before > 0) {
            // A level the price went right through between two looks: reached and broken at once.
            for (PriceZone each : scene.zones()) {
                boolean support = each.kind() == PriceZone.Kind.SUPPORT;
                if (support ? before > each.high() && price < each.low() : before < each.low() && price > each.high()) {
                    events.add(broken(scene, each, "zone:" + each.kind() + Math.round(each.middle() * 100)));
                }
            }
        }
        before = price;
        return events;
    }

    private MarketEvent broken(MarketScene scene, PriceZone zone, String key) {
        boolean support = zone.kind() == PriceZone.Kind.SUPPORT;
        Sentence broken = knocks(scene, zone, support ? -7 : 7);
        if (scene.carried()) broken = broken.with(body());
        return new MarketEvent(key + ":broken", support ? Direction.DOWN : Direction.UP, 60, broken, true);
    }

    private static Direction approach(PriceZone zone) {
        return zone.kind() == PriceZone.Kind.SUPPORT ? Direction.DOWN : Direction.UP;
    }

    /** A candle pattern of the last closed candle that reads as a turn away from the level; the everyday shapes do not count. */
    private static boolean turning(MarketScene scene, PriceZone zone) {
        Direction away = zone.kind() == PriceZone.Kind.SUPPORT ? Direction.UP : Direction.DOWN;
        for (PatternMatch match : scene.patterns()) {
            if (match.kind().category() == PatternCategory.CANDLE && !match.kind().frequent()
                    && match.knownIndex() == scene.last() && Direction.of(match.direction()) == away) return true;
        }
        return false;
    }

    private static int pitch(MarketScene scene, PriceZone zone) {
        boolean longLevel = zone.lastTouch() == null || scene.daily().isEmpty() || Duration.between(
                zone.lastTouch().atStartOfDay(java.time.ZoneOffset.UTC).toInstant(), scene.daily().getLast().time()).compareTo(LONG) > 0;
        return longLevel ? 55 : 62;
    }

    /** Two knocks at the level; a third one that many semitones away when the price left through it. */
    private static Sentence knocks(MarketScene scene, PriceZone zone, int leaving) {
        int base = pitch(scene, zone), velocity = Math.min(100, 76 + 4 * zone.touches());
        List<Tone> tones = new ArrayList<>();
        tones.add(new Tone(Track.THRESHOLD, 0, base, velocity, 250));
        tones.add(new Tone(Track.THRESHOLD, 320, base, velocity, 250));
        if (leaving != 0) tones.add(new Tone(Track.THRESHOLD, 640, base + leaving, velocity, 300));
        return new Sentence(leaving == 0 ? "level reached" : "level broken", tones);
    }

    /** Volume gives the event a body: a low note of the home voice under it. */
    static Sentence body() {
        return new Sentence("body", List.of(new Tone(Track.HOME, 0, Voicing.GROUND, 74, 1400)));
    }
}
