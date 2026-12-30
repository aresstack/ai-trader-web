package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.analysis.reference.PriceZone;
import com.aresstack.aitrader.analysis.reference.ReferenceAnalysis;
import com.aresstack.aitrader.analysis.sound.LongTermCharacter;
import com.aresstack.aitrader.analysis.sound.MarketTonality;
import com.aresstack.aitrader.analysis.sound.Tonality;
import com.aresstack.aitrader.domain.Candle;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Predicate;

/**
 * Makes the piece of one share: everything beside the lead voice's own notes. It is told what the closed
 * candles say ({@link #analyse}, {@link #take}) and, once a second, the running price ({@link #tick}); it
 * answers with the sentence to play next ({@link #next}). Sentences come at the seams of the piece (the walk
 * through the time levels), when an {@link EventSource} reports something, and at the end of a phrase of the
 * lead voice ({@link #phraseEnded}). An event is one sentence in a fixed word order: the event, the answers
 * of the indicators, the ending at home or away.
 *
 * <p>Deterministic: the same candles and prices at the same times give the same sentences. Times are
 * milliseconds on the player's clock. {@code analyse} may run on any thread; everything else belongs to
 * the one thread that plays.
 */
public final class Composer {
    /** The parts of the piece that are not events, by the names their choice is remembered under. */
    public static final String INSTRUMENT = "instrument", OVERTURE = "overture", LEVELS = "levels", HOME = "home",
            WITNESS = "witness", MANNER = "manner";

    /** What can be heard or left out, in words for the menu. */
    public record Choice(String id, String text) {
    }

    /** What the closed candles say; computed apart from the playing because the pattern recognition takes its time. */
    public record Analysis(List<Candle> candles, int closed, long periodSeconds, List<Candle> daily, int closedDays,
                           List<PatternMatch> patterns, List<PriceZone> zones, Tonality tonality, Home.Corridor corridor,
                           Levels levels, Witnesses witnesses, Manner manner, LongTermCharacter character,
                           double[] dailyCloses, double volumeRatio) {
    }

    private static final PatternRegistry REGISTRY = PatternRegistry.standard();
    private static final ReferenceAnalysis REFERENCE = new ReferenceAnalysis();
    /** The same walk through the levels is not played again sooner than this; a changed one waits this long after the last. */
    static final long LEVELS_AGAIN = 15 * 60_000, LEVELS_APART = 45_000;
    /** The same event is not said again sooner than this, and no longer said after waiting this long. */
    static final long EVENT_AGAIN = 15 * 60_000, EVENT_STALE = 20_000;
    /** Two endings of phrases lie at least this far apart. */
    static final long ENDING_APART = 12_000;
    /** The opening waits this long for the daily candles before it plays without them. */
    static final long OPENING_WAIT = 6_000;
    /** After the overture the piece is silent this long before it walks through the levels. */
    static final int AFTER_OVERTURE = 4_000;
    /** A change of where the price stands counts once it has lasted this many seconds. */
    static final int SETTLED = 3;

    private final List<EventSource> sources;
    private final Predicate<String> hears;
    private final Arranger arranger = new Arranger();
    private volatile Analysis analysis;
    private boolean opened;
    private boolean overtureSaid;
    private long firstTick = -1;
    private String situation;
    private String pending;
    private int pendingFor;
    private long lastLevels = Long.MIN_VALUE / 2;
    private Home home = Home.UNKNOWN;

    /**
     * @param sources the events to report, each with its own memory
     * @param hears   whether a part, by its id, is to be heard; asked every time, so that a choice holds at once
     */
    public Composer(List<EventSource> sources, Predicate<String> hears) {
        this.sources = List.copyOf(sources);
        this.hears = hears;
    }

    /** Every part that can be chosen: the fixed ones, then one per event source. */
    public List<Choice> choices() {
        List<Choice> choices = new ArrayList<>(List.of(
                new Choice(INSTRUMENT, "Instrument der Melodie nach dem langfristigen Verlauf der Aktie"),
                new Choice(OVERTURE, "Ouvertüre: der langfristige Verlauf im Zeitraffer, wenn die Aktie geöffnet wird"),
                new Choice(LEVELS, "Zeitebenen von lang nach kurz, wenn sich die Lage ändert (Streicher)"),
                new Choice(HOME, "Schluss einer Melodie: im üblichen Lauf oder entfernt davon (tiefe Fläche)"),
                new Choice(MANNER, "Spielweise der Melodie: eng und trocken in der Kompression, weit beim Ausbruch"),
                new Choice(WITNESS, "Indikatoren antworten auf ein Ereignis: Trend und Momentum (Flöte)")));
        for (EventSource source : sources) choices.add(new Choice(source.id(), source.text()));
        return choices;
    }

    /** Another share: the piece begins anew. */
    public void reset() {
        analysis = null;
        arranger.reset();
        for (EventSource source : sources) source.reset();
        opened = false;
        overtureSaid = false;
        firstTick = -1;
        situation = null;
        pending = null;
        lastLevels = Long.MIN_VALUE / 2;
        home = Home.UNKNOWN;
    }

    /**
     * Reads the closed candles. What comes from the daily candles alone is taken from the analysis before
     * when those have not changed.
     *
     * @param before the analysis before this one, or null
     */
    public static Analysis analyse(List<Candle> candles, int closed, long periodSeconds, List<Candle> daily, int closedDays,
                                   Analysis before) {
        List<PatternMatch> patterns = REGISTRY.detect(PatternSeries.of(candles, closed), EnumSet.allOf(PatternKind.class));
        Tonality tonality = MarketTonality.of(candles, closed);
        double[] chart = Series.closes(candles, closed, 400);
        boolean sameDays = before != null && before.daily() == daily && before.closedDays() == closedDays;
        double[] dailyCloses = sameDays ? before.dailyCloses() : Series.closes(daily, closedDays, 2100);
        List<PriceZone> zones = sameDays ? before.zones() : REFERENCE.zones(daily.subList(0, Math.min(closedDays, daily.size())));
        LongTermCharacter character = daily.isEmpty() ? null : sameDays ? before.character()
                : LongTermCharacter.of(daily, closedDays, before == null || before.character() == null ? null : before.character().kind());
        Home.Corridor corridor = dailyCloses.length >= Home.Corridor.FEWEST
                ? (sameDays ? before.corridor() : Home.Corridor.of(dailyCloses)) : Home.Corridor.of(chart);
        return new Analysis(candles, closed, periodSeconds, daily, closedDays, patterns, zones, tonality, corridor,
                Levels.of(dailyCloses, Direction.of(tonality), chart), Witnesses.of(candles, closed), Manner.of(chart),
                character, dailyCloses, volumeRatio(candles, closed));
    }

    /** The volume of the last closed candle against the mean of the twenty before it; NaN where volume is missing. */
    static double volumeRatio(List<Candle> candles, int closed) {
        int last = Math.min(closed, candles.size()) - 1;
        if (last < 20 || candles.get(last).volume() == null) return Double.NaN;
        double sum = 0;
        for (int i = last - 20; i < last; i++) {
            if (candles.get(i).volume() == null) return Double.NaN;
            sum += candles.get(i).volume().doubleValue();
        }
        return sum > 0 ? candles.get(last).volume().doubleValue() / (sum / 20) : Double.NaN;
    }

    /** The newest analysis; from any thread. */
    public void take(Analysis analysis) {
        this.analysis = analysis;
    }

    /** The newest analysis taken; null before the first. */
    public Analysis analysis() {
        return analysis;
    }

    /** The running price, once a second: seams and events are looked for and their sentences queued. */
    public void tick(double price, long now) {
        Analysis known = analysis;
        if (known == null || !(price > 0)) return;
        if (firstTick < 0) firstTick = now;
        Home stands = known.corridor() == null ? Home.UNKNOWN : known.corridor().at(price);
        MarketScene scene = new MarketScene(known.candles(), known.closed(), known.periodSeconds(), price, known.daily(),
                known.closedDays(), known.patterns(), known.zones(), known.tonality(), stands, known.levels(),
                known.witnesses(), known.manner(), known.character(), known.volumeRatio());
        String current = known.levels().signature() + "/" + stands.state();
        if (!opened) {
            // The opening: the overture where there is a long course, the walk through the levels, where the price stands.
            if (known.daily().isEmpty() && now - firstTick < OPENING_WAIT) return;
            opened = true;
            home = stands;
            situation = current;
            Sentence opening = overture(known);
            overtureSaid = !opening.isEmpty();
            if (hears.test(LEVELS)) {
                opening = opening.then(Writing.levels(known.levels()), AFTER_OVERTURE).then(ending(scene, 72), Voicing.PAUSE);
            }
            arranger.offer(opening, "opening", 90, now, 60_000, 0);
            lastLevels = now;
        }
        if (!overtureSaid && known.dailyCloses().length >= Writing.OVERTURE_FEWEST) {
            // The long course arrived after the opening: its overture is made up for, once.
            overtureSaid = true;
            arranger.offer(overture(known), "overture", 80, now, 60_000, 0);
        }
        // A change of the situation is a seam, once it has lasted a few seconds.
        if (current.equals(situation)) {
            pending = null;
            home = stands;
        } else if (current.equals(pending)) {
            if (++pendingFor >= SETTLED) {
                situation = current;
                home = stands;
                pending = null;
                if (hears.test(LEVELS)) {
                    long wait = Math.max(0, lastLevels + LEVELS_APART - now);
                    arranger.offer(Writing.levels(known.levels()).then(ending(scene, 72), Voicing.PAUSE),
                            "levels:" + current, 30, now, wait + 30_000, 0);
                    lastLevels = now + wait;
                }
            }
        } else {
            pending = current;
            pendingFor = 1;
        }
        for (EventSource source : sources) {
            List<MarketEvent> events = source.next(scene);
            if (!hears.test(source.id())) continue;
            for (MarketEvent event : events) {
                Sentence sentence = event.phrase();
                if (event.answered()) {
                    if (hears.test(WITNESS)) sentence = sentence.then(known.witnesses().answer(known.tonality()), Voicing.PAUSE);
                    sentence = sentence.then(ending(scene, 72), Voicing.PAUSE);
                }
                arranger.offer(sentence, event.key(), event.weight(), now, EVENT_STALE, EVENT_AGAIN);
            }
        }
    }

    /** The long course in time-lapse on the lead instrument; empty where it is not heard or too short. */
    private Sentence overture(Analysis known) {
        if (!hears.test(OVERTURE)) return Sentence.empty("overture");
        LeadInstrument lead = hears.test(INSTRUMENT) ? lead() : LeadInstrument.ELECTRIC_PIANO;
        return Writing.overture(known.dailyCloses(), known.levels().longest().tonality(), lead.overtureStep());
    }

    private Sentence ending(MarketScene scene, int lastPitch) {
        return hears.test(HOME) ? Writing.ending(scene.home().state(), scene.tonality(), lastPitch) : Sentence.empty("ending");
    }

    /** A phrase of the lead voice has ended on this note: its ending says where the price stands. */
    public void phraseEnded(int lastPitch, long now) {
        Analysis known = analysis;
        if (known == null || !opened || !hears.test(HOME) || arranger.busy(now)) return;
        arranger.offer(Writing.ending(home.state(), known.tonality(), lastPitch), "ending", 10, now, 1_500, ENDING_APART);
    }

    /** The sentence to begin now, or null. */
    public Sentence next(long now) {
        return arranger.next(now);
    }

    /** Whether a sentence is sounding: the lead voice steps back meanwhile. */
    public boolean sounding(long now) {
        return arranger.sounding(now);
    }

    /** The instrument the long course gives the lead voice; the electric piano while that course is not known. */
    public LeadInstrument lead() {
        Analysis known = analysis;
        return known == null || known.character() == null ? LeadInstrument.ELECTRIC_PIANO : LeadInstrument.of(known.character().kind());
    }

    /** How the lead voice plays now. */
    public Manner manner() {
        Analysis known = analysis;
        return known == null ? Manner.USUAL : known.manner();
    }

    /** Where the price stands against what is usual. */
    public Home home() {
        return home;
    }

    /** What the piece rests on, in a few German lines for a tooltip; empty before anything is known. */
    public String describe() {
        Analysis known = analysis;
        if (known == null) return "";
        StringBuilder text = new StringBuilder();
        if (known.character() != null && hears.test(INSTRUMENT)) {
            text.append(lead().label()).append(": ").append(known.character().kind().label())
                    .append(" (").append(known.character().reason().text()).append(")");
        }
        if (!known.levels().levels().isEmpty()) {
            if (!text.isEmpty()) text.append('\n');
            text.append("Zeitebenen: ");
            for (Levels.Level level : known.levels().levels()) {
                text.append(level.span().text()).append(level.direction() == Direction.UP ? " steigend" : level.direction() == Direction.DOWN
                        ? " fallend" : " ohne Richtung").append(level.span() == Levels.Span.NOW ? "" : ", ");
            }
        }
        if (home.state() != Home.State.UNKNOWN) {
            if (!text.isEmpty()) text.append('\n');
            text.append("Der Kurs steht ").append(home.state().text()).append('.');
        }
        return text.toString();
    }
}
