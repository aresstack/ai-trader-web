package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.sound.Tonality;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The formation voice: a chart formation is a motif made of its real corner points. While the formation is
 * open the motif stops on its last point; when a close confirms it the motif is led to its end beyond the
 * line; when it fails the motif falls back with an ending of its own. The family shows by itself: a double
 * bottom touches the same note twice, a triangle swings ever narrower. A formation that lasted long sounds
 * low, a short one high.
 */
final class FormationSource implements EventSource {
    /** A formation that spans more than this sounds an octave lower each time. */
    static final long DAY = 86_400, MONTH = 20 * DAY;
    static final int STEP = 300;

    private final Map<String, PatternMatch.Status> said = new HashMap<>();
    private boolean primed;

    @Override public String id() {
        return "formation";
    }

    @Override public String text() {
        return "Formation entsteht, bestätigt sich oder scheitert (Koto)";
    }

    @Override public void reset() {
        said.clear();
        primed = false;
    }

    @Override public List<MarketEvent> next(MarketScene scene) {
        List<MarketEvent> events = new ArrayList<>();
        Map<String, PatternMatch.Status> now = new HashMap<>();
        for (PatternMatch match : scene.patterns()) {
            if (match.kind().category() != PatternCategory.CHART || match.points().size() < 2) continue;
            if (match.startIndex() < 0 || match.startIndex() >= scene.candles().size()) continue;
            String key = "formation:" + match.kind().id() + "@" + scene.candles().get(match.startIndex()).time();
            now.put(key, match.status());
            PatternMatch.Status before = said.get(key);
            // What was there when the share was opened is not news; only what becomes known from then on.
            if (!primed || before == match.status() || match.status() == PatternMatch.Status.EXPIRED) continue;
            boolean fresh = Math.max(match.knownIndex(), match.resolvedIndex()) >= scene.last() - 1;
            if (!fresh) continue;
            events.add(new MarketEvent(key + ":" + match.status(), Direction.of(match.direction()),
                    match.status() == PatternMatch.Status.FORMING ? 40 : 70, motif(match, scene), true));
        }
        said.clear();
        said.putAll(now);
        primed = true;
        // Several at once: the weightiest two, the rest stays unsaid rather than crowding the piece.
        events.sort(Comparator.comparingInt(MarketEvent::weight).reversed());
        return events.size() > 2 ? new ArrayList<>(events.subList(0, 2)) : events;
    }

    static Sentence motif(PatternMatch match, MarketScene scene) {
        List<PatternMatch.Point> points = new ArrayList<>(match.points());
        points.sort(Comparator.comparingInt(PatternMatch.Point::index));
        int keep = match.status() == PatternMatch.Status.FORMING ? 5 : match.status() == PatternMatch.Status.CONFIRMED ? 3 : 2;
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        for (PatternMatch.Point point : points) {
            low = Math.min(low, point.price());
            high = Math.max(high, point.price());
        }
        List<PatternMatch.Point> played = points.subList(Math.max(0, points.size() - keep), points.size());
        long seconds = (match.endIndex() - match.startIndex() + 1L) * scene.periodSeconds();
        int centre = seconds >= MONTH ? 48 : seconds >= DAY ? 60 : 72;
        Tonality tonality = scene.tonality();
        List<Tone> tones = new ArrayList<>();
        int at = 0;
        for (PatternMatch.Point point : played) {
            // The corner points on the five steps of one octave, by where they lie between the formation's low and high.
            int step = high > low ? (int) Math.round((point.price() - low) / (high - low) * 4) : 2;
            tones.add(new Tone(Track.FORMATION, at, Voicing.pitch(tonality, step, centre), 92, 500));
            at += STEP;
        }
        Direction direction = Direction.of(match.direction());
        switch (match.status()) {
            case CONFIRMED -> {
                // Led to its end: one step beyond the formation, the way it broke out.
                int beyond = Voicing.pitch(tonality, direction == Direction.DOWN ? -1 : 5, centre);
                tones.add(new Tone(Track.FORMATION, at, beyond, 100, 900));
                if (scene.carried()) {
                    tones.add(new Tone(Track.FORMATION, at, beyond - 12, 92, 900));
                    tones.add(new Tone(Track.HOME, at, Voicing.GROUND, 74, 1400));
                }
            }
            case FAILED -> {
                // Its own ending: back to the middle, twice and short.
                int middle = Voicing.pitch(tonality, 2, centre);
                tones.add(new Tone(Track.FORMATION, at, middle, 80, 180));
                tones.add(new Tone(Track.FORMATION, at + 220, middle, 70, 180));
            }
            default -> {
            }
        }
        return new Sentence(match.kind().id() + " " + match.status().name().toLowerCase(), tones);
    }
}
