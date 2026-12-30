package com.aresstack.aitrader.domain.journal;

import com.aresstack.aitrader.domain.journal.JournalHabit.Kind;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Finds habits in the finished trades of one account. Every rule is plain counting and says how often it saw something;
 * none speaks up on fewer than a handful of cases.
 */
public final class JournalHabits {
    /** So many are shown at most: more nobody works on at once. */
    public static final int SHOWN = 3;
    /** Cases a rule needs before it says anything. */
    private static final int CASES = 3;
    private static final int GROUP = 5;
    /** A purchase this soon after a loss is rarely a new idea. */
    private static final Duration SOON = Duration.ofHours(2);

    private final List<JournalTrade> trades, gains, losses;
    private final JournalFigures figures;
    private final List<JournalHabit> found = new ArrayList<>();

    private JournalHabits(Collection<JournalTrade> all) {
        trades = all.stream().filter(JournalTrade::counted).toList();
        gains = where(JournalFigures::gain);
        losses = where(trade -> !JournalFigures.gain(trade));
        figures = JournalFigures.of(trades);
    }

    /** The habits worth telling, what cost most first; good ones fill up when little is wrong. */
    public static List<JournalHabit> of(Collection<JournalTrade> trades) {
        JournalHabits habits = new JournalHabits(trades);
        habits.look();
        return habits.found.stream().sorted(Comparator.comparing((JournalHabit habit) -> habit.kind().good()).thenComparing(JournalHabit::cost, Comparator.reverseOrder()))
                .limit(SHOWN).toList();
    }

    private void look() {
        holding();
        stops();
        sizes();
        fees();
        averagingDown();
        worthless();
        hurry();
        groups();
    }

    private List<JournalTrade> where(Predicate<JournalTrade> which) {
        return trades.stream().filter(which).toList();
    }

    private static double lost(Collection<JournalTrade> some) {
        return Math.max(0, -JournalFigures.sum(some, JournalTrade::result));
    }

    private void add(Kind kind, String sentence, String why, String advice, double cost, String lesson, List<JournalTrade> cases) {
        found.add(new JournalHabit(kind, sentence, why, advice, cost, lesson, cases.stream().map(JournalTrade::id).toList()));
    }

    private void holding() {
        if (gains.size() < CASES || losses.size() < CASES) return;
        double winners = figures.gainDays(), losers = figures.lossDays();
        if (winners > 0 && losers / winners >= 1.5) {
            List<JournalTrade> late = losses.stream().filter(trade -> trade.days() > winners).toList();
            add(Kind.HOLDS_LOSERS, "Verlierer hältst du " + JournalText.times(losers / winners) + " so lange wie Gewinner.",
                    "Ein Gewinner bleibt meist " + JournalText.span(winners) + " im Depot, ein Verlierer " + JournalText.span(losers) + " (mittlerer Wert aus "
                            + gains.size() + " Gewinnern und " + losses.size() + " Verlierern). Gezählt sind die Verluste aus "
                            + JournalText.ofTrades(late.size()) + ", die länger liefen als ein üblicher Gewinner.",
                    "Leg beim Kauf fest, wann Schluss ist, und lass die Order die Arbeit machen.", lost(late), "risiko/kopf-und-bauch", late);
        } else if (losers > 0 && winners / losers >= 1.5) {
            add(Kind.LETS_GAINS_RUN, "Gewinner lässt du laufen, Verlierer sind schnell weg.",
                    "Ein Gewinner bleibt meist " + JournalText.span(winners) + " im Depot, ein Verlierer nur " + JournalText.span(losers) + ".",
                    "Genau so soll es sein.", 0, "risiko/chance-zu-risiko", gains);
        }
    }

    private void stops() {
        List<JournalTrade> broken = where(trade -> trade.stopOutcome() == JournalTrade.StopOutcome.BROKEN);
        if (broken.size() >= 2) {
            double cost = JournalFigures.sum(broken, JournalTrade::beyondStop);
            add(Kind.IGNORES_STOP, "Deinen Stopp hast du " + broken.size() + "-mal nicht eingehalten.",
                    "Verkauft hast du erst unter dem geplanten Stopp. Gezählt ist nur, was der Verlust dadurch größer wurde.",
                    "Gib den Stopp gleich beim Kauf als Order mit auf, dann entscheidet kein Gefühl.", cost, "order/stop-und-stop-limit", broken);
        } else if (broken.isEmpty() && figures.stops() >= GROUP) {
            add(Kind.KEEPS_STOPS, "Deine Stopps hältst du ein.", "Bei " + figures.stops() + " Geschäften mit Stopp hast du keinen übergangen.",
                    "Bleib dabei, das schützt dich besser als jede Prognose.", 0, "order/ziel-und-stopp-zusammen", where(trade -> trade.stop() != null));
        }
        List<JournalTrade> without = losses.stream().filter(trade -> trade.stop() == null).toList();
        if (without.size() >= CASES) {
            List<JournalTrade> with = losses.stream().filter(trade -> trade.stop() != null).toList();
            double usual = with.size() >= CASES ? lost(with) / with.size() : 0;
            double mean = lost(without) / without.size();
            if (usual > 0 && mean < usual * 1.3) return;
            add(Kind.NO_STOP, usual > 0 ? "Ohne Stopp verlierst du " + JournalText.times(mean / usual) + " so viel wie mit Stopp."
                            : without.size() + " Verluste liefen ganz ohne Stopp.",
                    "Im Schnitt kostete ein Verlust ohne Stopp " + JournalText.euros(mean) + (usual > 0 ? ", mit Stopp " + JournalText.euros(usual)
                            + ". Gezählt ist der Unterschied." : ". Gezählt ist, was davon über deinen mittleren Gewinn hinausging."),
                    "Überleg dir vor jedem Kauf, wo du falsch lagst, und trag den Kurs als Stopp ein.",
                    without.stream().mapToDouble(trade -> Math.max(0, -trade.result().doubleValue() - (usual > 0 ? usual : figures.meanGain()))).sum(),
                    "risiko/wie-viel-darf-es-kosten", without);
        }
    }

    private void sizes() {
        if (gains.size() < CASES || losses.size() < CASES || figures.meanLoss() < figures.meanGain() * 1.3) return;
        double ratio = figures.meanLoss() / figures.meanGain();
        add(Kind.SMALL_GAINS, "Ein Verlust frisst " + JournalText.decimal(ratio) + " Gewinne auf.",
                "Ein Gewinn bringt im Schnitt " + JournalText.euros(figures.meanGain()) + ", ein Verlust kostet " + JournalText.euros(figures.meanLoss())
                        + ". So müssen " + Math.round(figures.neededHitRate()) + " von 100 Geschäften gelingen, bei dir sind es " + Math.round(figures.hitRate())
                        + ". Gezählt ist, was die Verluste größer waren als ein üblicher Gewinn.",
                "Kauf nur, wenn das Ziel mindestens doppelt so weit weg ist wie der Stopp.",
                losses.stream().mapToDouble(trade -> Math.max(0, -trade.result().doubleValue() - figures.meanGain())).sum(), "risiko/chance-zu-risiko", losses);
    }

    private void fees() {
        double won = figures.gains() * figures.meanGain() + figures.fees();
        if (trades.size() < GROUP || won <= 0 || figures.fees() < won * 0.2) return;
        add(Kind.FEES, "Gebühren kosten dich " + Math.round(100 * figures.fees() / won) + " % deiner Gewinne.",
                JournalText.euros(figures.fees()) + " Gebühren bei " + JournalText.ofTrades(trades.size()) + ", im Schnitt " + JournalText.euros(figures.fees() / trades.size())
                        + " je Geschäft.", "Handle seltener und dafür größer, oder an einem günstigeren Handelsplatz.", figures.fees(),
                "order/gebuehren-und-gewinnschwelle", trades);
    }

    private void averagingDown() {
        List<JournalTrade> down = where(JournalTrade::averagedDown);
        if (down.size() < CASES || lost(down) <= 0) return;
        add(Kind.AVERAGES_DOWN, "Nachkaufen im Minus hat dich Geld gekostet.",
                "Bei " + JournalText.ofTrades(down.size()) + " hast du nach einem Kursrückgang nachgelegt. Zusammen brachten sie " + JournalText.signed(-lost(down)) + ".",
                "Nachkaufen nur nach Plan, nie um den Einstand schöner zu machen.", lost(down), "ruecksetzer/nachkaufen", down);
    }

    private void worthless() {
        List<JournalTrade> ended = losses.stream().filter(trade -> trade.last().kind() == JournalExecution.Kind.KNOCK_OUT
                || trade.last().kind() == JournalExecution.Kind.EXPIRY).toList();
        if (ended.size() < 2) return;
        add(Kind.WORTHLESS_END, ended.size() + " Scheine hast du bis zum bitteren Ende gehalten.",
                "Sie endeten mit Verlust durch Knock-out oder am letzten Tag, nicht durch deinen Verkauf.",
                "Verkauf einen Schein, solange er noch Zeitwert hat, und schau vor dem Kauf auf die Restlaufzeit.", lost(ended), "derivate/zeitwert", ended);
    }

    private void hurry() {
        List<JournalTrade> hasty = where(trade -> trade.first().timeKnown() && losses.stream().anyMatch(loss -> loss != trade && loss.last().timeKnown()
                && !loss.ended().isAfter(trade.opened()) && Duration.between(loss.ended(), trade.opened()).compareTo(SOON) <= 0));
        if (hasty.size() < CASES || lost(hasty) <= 0) return;
        add(Kind.HURRIES_BACK, "Käufe kurz nach einem Verlust gehen dir schief.",
                JournalText.trades(hasty.size()) + " hast du innerhalb von zwei Stunden nach einem Verlust begonnen. Zusammen brachten sie " + JournalText.signed(-lost(hasty)) + ".",
                "Mach nach einem Verlust Pause bis zum nächsten Tag.", lost(hasty), "risiko/kopf-und-bauch", hasty);
    }

    private void groups() {
        weakest(JournalReview.Aspect.REASON, Kind.WEAK_REASON, "Käufe mit dem Grund „%s“ kosten dich Geld.", "pruefen/fallzahl-und-zufall");
        weakest(JournalReview.Aspect.PRODUCT, Kind.WEAK_PRODUCT, "%s: Hier verlierst du unterm Strich Geld.", "derivate/produkt-waehlen");
        weakest(JournalReview.Aspect.SECURITY, Kind.WEAK_SECURITY, "Mit %s liegst du immer wieder daneben.", "risiko/klumpen-erkennen");
        weakest(JournalReview.Aspect.HOUR, Kind.WEAK_HOUR, "Käufe zur Tageszeit „%s“ laufen schlecht.", "risiko/kopf-und-bauch");
        // Only this one: that losses are held longer than gains is told by holding().
        JournalReview.groups(trades, JournalReview.Aspect.HELD).stream().filter(group -> group.name().equals(JournalReview.SAME_DAY))
                .forEach(group -> weak(group, Kind.DAY_TRADES, "Kaufen und am selben Tag verkaufen kostet dich Geld.", "pruefen/kosten"));
        List<JournalReview.Group> reasons = JournalReview.groups(trades, JournalReview.Aspect.REASON);
        if (reasons.isEmpty()) return;
        JournalReview.Group best = reasons.getLast();
        if (JournalReview.known(best) && best.trades().size() >= GROUP && best.figures().total() > 0 && best.figures().hitRate() >= 50) {
            add(Kind.STRONG_REASON, "Am besten läuft es bei dir mit dem Grund „" + best.name() + "“.", group(best), "Davon darf es mehr sein.", 0,
                    "pruefen/fallzahl-und-zufall", best.trades());
        }
    }

    /** The group that cost most. */
    private void weakest(JournalReview.Aspect aspect, Kind kind, String sentence, String lesson) {
        JournalReview.groups(trades, aspect).stream().filter(JournalReview::known).filter(group -> group.trades().size() >= GROUP).findFirst()
                .ifPresent(worst -> weak(worst, kind, String.format(sentence, worst.name()), lesson));
    }

    /** Tells of a group that lost money, as long as not simply everything is a loss. */
    private void weak(JournalReview.Group group, Kind kind, String sentence, String lesson) {
        int rest = trades.size() - group.trades().size();
        if (rest == 0 || group.trades().size() < GROUP || group.figures().total() >= 0 || group.figures().hitRate() >= 50) return;
        double others = (figures.total() - group.figures().total()) / rest;
        if (others <= group.figures().mean()) return;
        add(kind, sentence, group(group) + " Alles andere brachte im Schnitt " + JournalText.signed(others) + " je Geschäft.",
                "Lass das eine Weile weg und schau, ob dein Ergebnis besser wird.", -group.figures().total(), lesson, group.trades());
    }

    private static String group(JournalReview.Group group) {
        JournalFigures figures = group.figures();
        return figures.gains() + " von " + figures.count() + " Geschäften mit Gewinn, zusammen " + JournalText.signed(figures.total()) + ".";
    }
}
