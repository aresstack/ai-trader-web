package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.reference.PriceZone;
import com.aresstack.aitrader.analysis.sound.Tonality;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventSourcesTest {
    private static final List<Candle> CHART = Courses.candles(120, 60, 1000, i -> 100 + 0.01 * i);
    private static final PriceZone SUPPORT = new PriceZone(PriceZone.Kind.SUPPORT, 94.5, 95.5, 3, LocalDate.of(2019, 6, 1));

    private static MarketScene scene(List<Candle> candles, double price, List<PatternMatch> patterns, List<PriceZone> zones,
                                     List<Candle> daily, double volumeRatio) {
        return new MarketScene(candles, candles.size(), 60, price, daily, daily.size(), patterns, zones, Tonality.MAJOR,
                Home.UNKNOWN, Levels.NONE, Witnesses.SILENT, Manner.USUAL, null, volumeRatio);
    }

    private static MarketScene at(double price, List<PatternMatch> patterns, double volumeRatio) {
        return scene(CHART, price, patterns, List.of(SUPPORT), List.of(), volumeRatio);
    }

    private static List<Integer> pitches(Sentence sentence, Track track) {
        return sentence.tones().stream().filter(tone -> tone.track() == track).map(Tone::pitch).toList();
    }

    @Test void everySourceHasItsOwnNameAndWords() {
        Set<String> ids = new HashSet<>();
        for (EventSource source : EventSources.standard()) {
            assertTrue(ids.add(source.id()), source.id());
            assertFalse(source.text().isBlank());
            assertTrue(source.next(at(100, List.of(), Double.NaN)).isEmpty(), "a quiet market reports nothing: " + source.id());
        }
    }

    @Test void twoKnocksWhenALevelIsReachedOnceAndAThirdWhenItBreaks() {
        ZoneSource zone = new ZoneSource();
        assertTrue(zone.next(at(100, List.of(), Double.NaN)).isEmpty());
        List<MarketEvent> reached = zone.next(at(95.3, List.of(), Double.NaN));
        assertEquals(1, reached.size());
        assertEquals(List.of(55, 55), pitches(reached.getFirst().phrase(), Track.THRESHOLD), "a level of long standing knocks low");
        assertFalse(reached.getFirst().phrase().uses(Track.HOME), "no volume, no body");
        assertTrue(zone.next(at(95.1, List.of(), Double.NaN)).isEmpty(), "still at the level: said once");

        List<MarketEvent> broken = zone.next(at(94.0, List.of(), 2.0));
        assertEquals(1, broken.size());
        assertEquals(List.of(55, 55, 48), pitches(broken.getFirst().phrase(), Track.THRESHOLD), "the third knock falls away");
        assertEquals(List.of(Voicing.GROUND), pitches(broken.getFirst().phrase(), Track.HOME), "volume gives it a body");
        assertEquals(Direction.DOWN, broken.getFirst().direction());

        // Back up into the band and out at the top: touched and left the way it came, nothing broke.
        assertEquals(1, zone.next(at(95.0, List.of(), Double.NaN)).size());
        assertTrue(zone.next(at(96.5, List.of(), Double.NaN)).isEmpty());
    }

    @Test void aLevelThePriceFallsRightThroughIsStillSaid() {
        ZoneSource zone = new ZoneSource();
        assertTrue(zone.next(at(96.5, List.of(), Double.NaN)).isEmpty());
        List<MarketEvent> through = zone.next(at(93.5, List.of(), Double.NaN));
        assertEquals(1, through.size());
        assertEquals(List.of(55, 55, 48), pitches(through.getFirst().phrase(), Track.THRESHOLD));
        assertTrue(zone.next(at(93.4, List.of(), Double.NaN)).isEmpty());
        // Back up through a support is no break of it.
        assertTrue(zone.next(at(96.5, List.of(), Double.NaN)).isEmpty());
    }

    @Test void aTurningCandleSoundsOnlyAtALevel() {
        PatternMatch hammer = PatternMatch.candles(PatternKind.HAMMER, CHART.size() - 1, CHART.size() - 1);
        ZoneSource zone = new ZoneSource();
        assertTrue(zone.next(at(100, List.of(hammer), Double.NaN)).isEmpty(), "a hammer in the open says nothing");
        assertEquals(1, zone.next(at(95.2, List.of(), Double.NaN)).size());
        List<MarketEvent> turn = zone.next(at(95.2, List.of(hammer), Double.NaN));
        assertEquals(1, turn.size());
        assertEquals(List.of(50, 55, 62), pitches(turn.getFirst().phrase(), Track.THRESHOLD), "flinches down and springs back");
        assertTrue(zone.next(at(95.2, List.of(hammer), Double.NaN)).isEmpty(), "once");
        // An everyday shape, or one that points into the level, is no turn.
        ZoneSource other = new ZoneSource();
        other.next(at(95.2, List.of(), Double.NaN));
        assertTrue(other.next(at(95.2, List.of(PatternMatch.candles(PatternKind.DRAGONFLY_DOJI, 119, 119),
                PatternMatch.candles(PatternKind.HANGING_MAN, 119, 119)), Double.NaN)).isEmpty());
    }

    private static PatternMatch doubleBottom(PatternMatch.Status status, int known, int resolved) {
        return new PatternMatch(PatternKind.DOUBLE_BOTTOM, PatternDirection.BULLISH, 60, 100, known, status, resolved,
                List.of(new PatternMatch.Point(60, 104, ""), new PatternMatch.Point(72, 100, "Boden"),
                        new PatternMatch.Point(86, 102, ""), new PatternMatch.Point(100, 100, "Boden")), List.of(), "");
    }

    @Test void aFormationIsAMotifOfItsCornerPointsOpenThenLedToItsEndOrFallingBack() {
        FormationSource formation = new FormationSource();
        PatternMatch old = new PatternMatch(PatternKind.RECTANGLE, PatternDirection.NEUTRAL, 5, 30, 30, PatternMatch.Status.FORMING, -1,
                List.of(new PatternMatch.Point(5, 100, ""), new PatternMatch.Point(30, 101, "")), List.of(), "");
        assertTrue(formation.next(at(100, List.of(old), Double.NaN)).isEmpty(), "what was there when the share was opened is not news");

        List<MarketEvent> open = formation.next(at(100, List.of(old, doubleBottom(PatternMatch.Status.FORMING, 119, -1)), Double.NaN));
        assertEquals(1, open.size());
        // High, bottom, middle, bottom again on the scale of C major: the same low note twice.
        assertEquals(List.of(81, 72, 76, 72), pitches(open.getFirst().phrase(), Track.FORMATION));
        assertTrue(formation.next(at(100, List.of(old, doubleBottom(PatternMatch.Status.FORMING, 119, -1)), Double.NaN)).isEmpty());

        List<MarketEvent> confirmed = formation.next(at(100, List.of(old, doubleBottom(PatternMatch.Status.CONFIRMED, 110, 119)), 2.0));
        assertEquals(1, confirmed.size());
        List<Integer> led = pitches(confirmed.getFirst().phrase(), Track.FORMATION);
        assertEquals(List.of(72, 76, 72, 84, 72), led, "the last points, then one step above the formation, doubled by the volume");
        assertTrue(confirmed.getFirst().phrase().uses(Track.HOME));
        assertTrue(confirmed.getFirst().weight() > open.getFirst().weight());

        FormationSource failing = new FormationSource();
        failing.next(at(100, List.of(doubleBottom(PatternMatch.Status.FORMING, 110, -1)), Double.NaN));
        List<MarketEvent> failed = failing.next(at(100, List.of(doubleBottom(PatternMatch.Status.FAILED, 110, 119)), Double.NaN));
        assertEquals(List.of(76, 72, 76, 76), pitches(failed.getFirst().phrase(), Track.FORMATION), "falls back to the middle, twice and short");
        // A formation that ran out says nothing, and neither does one that resolved long ago.
        FormationSource silent = new FormationSource();
        silent.next(at(100, List.of(), Double.NaN));
        assertTrue(silent.next(at(100, List.of(doubleBottom(PatternMatch.Status.EXPIRED, 80, 100),
                doubleBottom(PatternMatch.Status.CONFIRMED, 80, 90)), Double.NaN)).isEmpty());
    }

    @Test void aLongFormationSoundsLowerThanAShortOne() {
        MarketScene minutes = at(100, List.of(), Double.NaN);
        MarketScene days = new MarketScene(CHART, CHART.size(), 86_400, 100, List.of(), 0, List.of(), List.of(), Tonality.MAJOR,
                Home.UNKNOWN, Levels.NONE, Witnesses.SILENT, Manner.USUAL, null, Double.NaN);
        PatternMatch match = doubleBottom(PatternMatch.Status.FORMING, 119, -1);
        int high = pitches(FormationSource.motif(match, minutes), Track.FORMATION).getFirst();
        int low = pitches(FormationSource.motif(match, days), Track.FORMATION).getFirst();
        assertEquals(24, high - low, "forty minutes against forty days: two octaves");
    }

    @Test void priceAndMomentumPartingWaysAreTwoVoicesInContraryMotion() {
        // A steep run to a first high, a dip, then a slow crawl to a slightly higher high and three lower closes.
        List<Double> closes = new ArrayList<>();
        for (int i = 0; i < 40; i++) closes.add(100 + 0.02 * Math.sin(i));
        for (int i = 1; i <= 8; i++) closes.add(100 + 0.6 * i);
        for (int i = 1; i <= 6; i++) closes.add(104.8 - 0.35 * i);
        for (int i = 1; i <= 14; i++) closes.add(102.7 + 0.16 * i + (i % 2 == 0 ? -0.12 : 0));
        closes.add(104.9);
        closes.add(104.5);
        closes.add(104.2);
        closes.add(104.0);
        List<Candle> candles = Courses.candles(closes.size(), 60, 0, closes::get);
        DivergenceSource divergence = new DivergenceSource();
        List<MarketEvent> events = divergence.next(scene(candles, 104, List.of(), List.of(), List.of(), Double.NaN));
        assertEquals(1, events.size(), "a higher high on weaker momentum");
        List<Tone> tones = events.getFirst().phrase().tones();
        assertEquals(4, tones.size());
        assertTrue(tones.get(1).pitch() > tones.get(0).pitch(), "the lower voice goes up with the price");
        assertTrue(tones.get(3).pitch() < tones.get(2).pitch(), "the higher voice goes down with the momentum");
        assertEquals(tones.get(0).at(), tones.get(2).at(), "at once");
        assertTrue(divergence.next(scene(candles, 104, List.of(), List.of(), List.of(), Double.NaN)).isEmpty(), "said once");
        // A new high on stronger momentum is none.
        List<Candle> healthy = Courses.candles(80, 60, 0, i -> 100 + 0.1 * i + (i % 9 == 0 ? 0.5 : 0) - (i >= 77 ? 0.4 * (i - 76) : 0));
        assertTrue(new DivergenceSource().next(scene(healthy, 104, List.of(), List.of(), List.of(), Double.NaN)).isEmpty());
    }

    @Test void theCrossOfTheAveragesIsSaidOnItsDayAndChangesNoKey() {
        // A long slow fall, then a rise: the average of 50 days comes up through that of 200.
        List<Candle> daily = Courses.candles(420, 86_400, 0, i -> i < 260 ? 100 - 0.05 * i : 87 + 0.25 * (i - 260));
        AverageCrossSource cross = new AverageCrossSource();
        int said = 0;
        for (int closed = 205; closed <= daily.size(); closed++) {
            List<MarketEvent> events = cross.next(new MarketScene(CHART, CHART.size(), 60, 100, daily, closed, List.of(), List.of(),
                    Tonality.MINOR, Home.UNKNOWN, Levels.NONE, Witnesses.SILENT, Manner.USUAL, null, Double.NaN));
            for (MarketEvent event : events) {
                said++;
                assertEquals(Direction.UP, event.direction());
                List<Integer> notes = pitches(event.phrase(), Track.WITNESS);
                assertEquals(3, notes.size());
                assertTrue(notes.get(0) < notes.get(1) && notes.get(1) < notes.get(2), "rises, in the scale the music is in");
                assertFalse(event.answered());
            }
            assertTrue(cross.next(new MarketScene(CHART, CHART.size(), 60, 100, daily, closed, List.of(), List.of(), Tonality.MINOR,
                    Home.UNKNOWN, Levels.NONE, Witnesses.SILENT, Manner.USUAL, null, Double.NaN)).isEmpty(), "once a day at most");
        }
        assertEquals(1, said, "the averages cross once");
    }
}
