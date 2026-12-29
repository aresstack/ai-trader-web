package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.sound.LongTermCharacter;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComposerTest {
    /** Eight years of a steady rise. */
    private static final List<Candle> DAILY = Courses.candles(2000, 86_400, 1000, Courses.rising(40, 0.0005));
    private static final double TODAY = DAILY.getLast().close().doubleValue();
    /** Two hours of minutes around today's price. */
    private static final List<Candle> CHART = Courses.candles(120, 60, 1000, i -> TODAY * (1 + 0.0002 * Math.sin(i * 0.7)));

    /** An event source that reports what the test tells it to. */
    private static final class Told implements EventSource {
        final List<MarketEvent> waiting = new ArrayList<>();
        int resets;

        @Override public String id() {
            return "told";
        }

        @Override public String text() {
            return "Was der Test meldet";
        }

        @Override public List<MarketEvent> next(MarketScene scene) {
            List<MarketEvent> events = List.copyOf(waiting);
            waiting.clear();
            return events;
        }

        @Override public void reset() {
            resets++;
        }
    }

    private static Composer composer(Told told, Predicate<String> hears) {
        Composer composer = new Composer(List.of(told), hears);
        composer.take(Composer.analyse(CHART, CHART.size(), 60, DAILY, DAILY.size(), null));
        return composer;
    }

    /** Runs the piece for some seconds at one price and collects the sentences in the order they begin. */
    private static List<Sentence> play(Composer composer, double price, long from, int seconds) {
        List<Sentence> played = new ArrayList<>();
        for (long now = from; now < from + seconds * 1000L; now += 100) {
            if (now % 1000 == 0) composer.tick(price, now);
            Sentence next = composer.next(now);
            if (next != null) played.add(next);
        }
        return played;
    }

    private static MarketEvent event(String key, boolean answered) {
        return new MarketEvent(key, Direction.UP, 60, new Sentence(key, List.of(new Tone(Track.THRESHOLD, 0, 62, 80, 200))), answered);
    }

    @Test void theAnalysisReadsWhatTheMusicRestsOn() {
        Composer.Analysis analysis = Composer.analyse(CHART, CHART.size(), 60, DAILY, DAILY.size(), null);
        assertEquals(LongTermCharacter.Kind.STEADY_RISE, analysis.character().kind());
        assertTrue(analysis.corridor().holds());
        assertEquals(Direction.UP, analysis.levels().longest());
        assertEquals(1.0, analysis.volumeRatio(), 1e-9);
        // The same days are not read twice.
        Composer.Analysis again = Composer.analyse(CHART, CHART.size(), 60, DAILY, DAILY.size(), analysis);
        assertTrue(again.character() == analysis.character() && again.corridor() == analysis.corridor() && again.zones() == analysis.zones());
        // Without daily candles the chart's own closes say what is usual, and no long course is claimed.
        Composer.Analysis alone = Composer.analyse(CHART, CHART.size(), 60, List.of(), 0, null);
        assertNull(alone.character());
        assertNotNull(alone.corridor());
    }

    @Test void theOpeningIsOvertureThenTheLevelsThenWhereThePriceStands() {
        Composer composer = composer(new Told(), id -> true);
        assertEquals(LeadInstrument.NYLON_GUITAR, composer.lead());
        List<Sentence> played = play(composer, TODAY, 0, 60);
        assertEquals(1, played.size(), "a quiet market: the opening and nothing more");
        Sentence opening = played.getFirst();
        List<Tone> tones = opening.tones();
        int overtureEnds = tones.stream().filter(tone -> tone.track() == Track.LEAD).mapToInt(tone -> tone.at() + tone.length()).max().orElseThrow();
        int levelsBegin = tones.stream().filter(tone -> tone.track() == Track.LEVELS).mapToInt(Tone::at).min().orElseThrow();
        int levelsEnd = tones.stream().filter(tone -> tone.track() == Track.LEVELS).mapToInt(tone -> tone.at() + tone.length()).max().orElseThrow();
        int endingBegins = tones.stream().filter(tone -> tone.track() == Track.HOME && tone.at() > levelsBegin).mapToInt(Tone::at).min().orElseThrow();
        assertTrue(overtureEnds < levelsBegin && levelsEnd <= endingBegins, "one after the other");
        assertEquals(Home.State.HOME, composer.home().state());
        assertTrue(composer.describe().contains("Nylongitarre") && composer.describe().contains("Zeitebenen"), composer.describe());
        neverMoreThanThreeVoices(opening);
    }

    private static void neverMoreThanThreeVoices(Sentence sentence) {
        for (int at = 0; at < sentence.length(); at += 50) {
            Set<Track> sounding = new HashSet<>();
            for (Tone tone : sentence.tones()) if (tone.at() <= at && at < tone.at() + tone.length()) sounding.add(tone.track());
            assertTrue(sounding.size() <= 3, "at " + at + ": " + sounding);
        }
    }

    @Test void theSameDataIsTheSamePiece() {
        Told first = new Told(), second = new Told();
        Composer one = composer(first, id -> true), two = composer(second, id -> true);
        List<Sentence> a = new ArrayList<>(play(one, TODAY, 0, 30)), b = new ArrayList<>(play(two, TODAY, 0, 30));
        first.waiting.add(event("zone", true));
        second.waiting.add(event("zone", true));
        a.addAll(play(one, TODAY * 0.9, 30_000, 120));
        b.addAll(play(two, TODAY * 0.9, 30_000, 120));
        assertEquals(a, b);
        assertTrue(a.size() >= 3, "opening, event, seam: " + a.stream().map(Sentence::name).toList());
    }

    @Test void aPriceThatLeavesTheUsualIsASeamOnceItHasLasted() {
        Composer composer = composer(new Told(), id -> true);
        play(composer, TODAY, 0, 30);
        // Two seconds away and back: no seam.
        assertTrue(play(composer, TODAY * 0.9, 30_000, 2).isEmpty());
        assertTrue(play(composer, TODAY, 32_000, 60).isEmpty());
        assertEquals(Home.State.HOME, composer.home().state());
        // Away for good: the levels are walked through again, and the ending does not rest.
        List<Sentence> seam = play(composer, TODAY * 0.9, 92_000, 60);
        assertEquals(1, seam.size());
        assertTrue(seam.getFirst().uses(Track.LEVELS));
        assertEquals(List.of(43, 50), seam.getFirst().tones().stream().filter(tone -> tone.track() == Track.HOME).map(Tone::pitch).sorted().toList());
        assertEquals(Home.State.AWAY, composer.home().state());
        assertTrue(play(composer, TODAY * 0.9, 152_000, 120).isEmpty(), "the same situation is not said again");
    }

    @Test void anEventIsOneSentenceEventThenWitnessesThenTheEnding() {
        Told told = new Told();
        Composer composer = composer(told, id -> true);
        play(composer, TODAY, 0, 30);
        told.waiting.add(event("zone:1", true));
        List<Sentence> played = play(composer, TODAY, 30_000, 20);
        assertEquals(1, played.size());
        Sentence sentence = played.getFirst();
        assertEquals(Track.THRESHOLD, sentence.tones().getFirst().track());
        assertEquals(Track.HOME, sentence.tones().getLast().track());
        neverMoreThanThreeVoices(sentence);
        // The same event again within minutes is not said twice; one that needs no answer stands alone.
        told.waiting.add(event("zone:1", true));
        told.waiting.add(event("cross", false));
        List<Sentence> next = play(composer, TODAY, 50_000, 20);
        assertEquals(1, next.size());
        assertEquals(1, next.getFirst().tones().size());
    }

    @Test void everyPartCanBeLeftOut() {
        Told told = new Told();
        Set<String> off = new HashSet<>(Set.of(Composer.OVERTURE, Composer.HOME, "told"));
        Composer composer = composer(told, id -> !off.contains(id));
        List<Sentence> opening = play(composer, TODAY, 0, 30);
        assertEquals(1, opening.size());
        assertFalse(opening.getFirst().uses(Track.LEAD), "no overture");
        assertFalse(opening.getFirst().uses(Track.HOME), "no ending");
        told.waiting.add(event("zone", true));
        assertTrue(play(composer, TODAY, 30_000, 20).isEmpty(), "the source is asked, but not heard");
        assertTrue(told.waiting.isEmpty(), "its memory goes on, so that switching it on later tells nothing old");
        composer.phraseEnded(72, 50_000);
        assertNull(composer.next(50_000));
        // Switched on again, it holds at once.
        off.clear();
        composer.phraseEnded(72, 60_000);
        assertNotNull(composer.next(60_000));
        composer.phraseEnded(72, 65_000);
        assertNull(composer.next(66_000), "endings keep their distance");
        off.add(Composer.INSTRUMENT);
        assertFalse(composer.describe().contains("Nylongitarre"));
        assertEquals(7, composer.choices().size());
        composer.reset();
        assertEquals(1, told.resets);
        assertEquals(LeadInstrument.ELECTRIC_PIANO, composer.lead());
        assertEquals("", composer.describe());
    }

    @Test void withoutDailyCandlesTheOpeningWaitsAMomentAndThenPlaysWithoutTheLongCourse() {
        Composer composer = new Composer(List.of(), id -> true);
        composer.take(Composer.analyse(CHART, CHART.size(), 60, List.of(), 0, null));
        assertTrue(play(composer, TODAY, 0, 5).isEmpty());
        List<Sentence> played = play(composer, TODAY, 5_000, 20);
        assertEquals(1, played.size());
        assertFalse(played.getFirst().uses(Track.LEAD), "no long course, no overture");
        assertTrue(played.getFirst().uses(Track.LEVELS));
        // The long course arrives late: its overture is made up for, once.
        composer.take(Composer.analyse(CHART, CHART.size(), 60, DAILY, DAILY.size(), composer.analysis()));
        List<Sentence> late = play(composer, TODAY, 25_000, 90);
        assertTrue(late.getFirst().uses(Track.LEAD), late.stream().map(Sentence::name).toList().toString());
        assertEquals(1, late.stream().filter(sentence -> sentence.uses(Track.LEAD)).count());
    }
}
