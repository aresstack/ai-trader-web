package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.PastCase;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The measured track record as tools of the desk, so that an advisor answers "is it worth buying after this
 * pattern?" with figures and not from a textbook. The tools read; one of them can hold the measurement up.
 */
public final class EvidenceTools {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    /** So many signals are answered in full at once; with more the question has to say which one it means. */
    private static final int MOST_ANSWERS = 4;
    private static final int MOST_NAMED = 25;
    private static final int LIST = 15;
    /** So many single cases are told of each signal. */
    private static final int CASES = 25;

    private EvidenceTools() {
    }

    public static void register(DeskToolbox toolbox, Evidence evidence, ShareReading.Reader reader) {
        toolbox.topic(ToolTopic.of("evidence", "how often a pattern, a candle, an indicator signal or a strategy was right in the past, and which "
                        + "shares give such a signal now", "",
                "wie oft", "trefferquote", "erfolgsquote", "zuverlässig", "verlässlich", "bewährt", "wahrscheinlich", "muster",
                "formation", "signal", "kerze", "statistisch"));
        DeskTool.Parameter market = text("market", "us, de or eur; leave out for all measured shares.", false);
        DeskTool.Parameter trend = text("trend", "Where the share itself was heading: up, sideways or down against its 200-day average; leave out for any.", false);
        DeskTool.Parameter phase = text("phase", "How the whole market was doing: rising, mixed or falling; leave out for any.", false);
        toolbox.register(new DeskTool("evidence_ask",
                "How often a chart pattern, candlestick pattern, indicator signal, strategy or price setback was right in the past, measured on "
                        + "years of daily prices of hundreds of shares: price move after 1, 5, 10, 20 and 60 trading days, always next to what comparable "
                        + "shares did over the same days without the signal, with number of cases, uncertainty and costs, and next to what a "
                        + "typical warrant (Optionsschein, Call) on the share would have brought. Ask this before you "
                        + "say that a pattern is good or bad, and quote the number of cases and the usual figure with it. 'No measurable "
                        + "difference' is a result: say so.",
                List.of(text("signal", "Name or id of the signal, German or English, e.g. Hammer, Doppelboden, RSI unter 30, Tagesverlust 5.", true),
                        text("security", "Name, WKN or ISIN of a share: takes the situation this share is in now. Leave out for a general answer.", false),
                        market, trend, phase),
                arguments -> DeskToolResult.text(ask(evidence, reader, arguments))));
        toolbox.register(new DeskTool("evidence_share",
                "What a share gives at the moment: every pattern and signal of its last trading days on daily candles, each with its measured "
                        + "track record in the share's present situation, the measurable ones first.",
                List.of(text("security", "Name, WKN or ISIN; leave out for the security the user is looking at.", false),
                        number("days", "Trading days to look back, 1 to 20. Default 3.")),
                arguments -> DeskToolResult.text(share(evidence, reader, string(arguments, "security"), number(arguments, "days", 3, 20)))));
        toolbox.register(new DeskTool("evidence_ranking",
                "Which signals had a measurable advantage or disadvantage in a situation, best first, and how many were tested and showed "
                        + "none. Use it to find out what is worth looking at, not what sounds good.",
                List.of(market, trend, phase,
                        text("family", "pullback, chart, candle, indicator or strategy; leave out for all.", false),
                        number("days", "Trading days after the signal: 1, 5, 10, 20 or 60. Default 10.")),
                arguments -> DeskToolResult.text(ranking(evidence, situation(arguments), string(arguments, "family"), number(arguments, "days", 10, 60)))));
        toolbox.register(new DeskTool("evidence_found",
                "Which shares of a market gave a signal in the last trading days.",
                List.of(text("signal", "Name or id of the signal, as in evidence_ask.", true), market,
                        number("days", "Trading days to look back, 1 to 20. Default 1: the last finished trading day.")),
                arguments -> DeskToolResult.text(found(evidence, string(arguments, "signal"), market(string(arguments, "market")), number(arguments, "days", 1, 20)))));
        toolbox.register(new DeskTool("evidence_cases",
                "Single cases from the past: when a signal came at which share, and what became of a purchase at the next open, with the share and "
                        + "with a typical warrant. For one share every case and how many of them ended higher, for all shares the newest ones. Use it to show "
                        + "what a signal looked like in practice or how a share behaved after it before. One share has few cases, they are examples "
                        + "and no proof: how good a signal is says evidence_ask.",
                List.of(text("signal", "Name or id of the signal, as in evidence_ask.", true),
                        text("security", "Name, WKN or ISIN of a share; leave out for all measured shares.", false), market, trend, phase,
                        number("days", "Trading days the share is held: 1, 5, 10, 20 or 60. Default 10.")),
                arguments -> DeskToolResult.text(cases(evidence, reader, arguments))));
        toolbox.register(DeskTool.of("evidence_status",
                "How far the measurement of patterns and signals is, what it rests on, and what its limits are.",
                arguments -> DeskToolResult.text(status(evidence.status()) + "\n" + EvidenceText.LIMITS)));
        toolbox.register(new DeskTool("evidence_pause",
                "Stops the measurement of patterns and signals where it is, for example because the user needs the computer for something "
                        + "else, or lets it go on. It runs in the background on daily prices; what is measured can still be read. It goes on "
                        + "by itself with the next start of the program.",
                List.of(new DeskTool.Parameter("resume", "true to let it go on; leave out to stop it.", DeskTool.Kind.FLAG, false)),
                arguments -> {
                    if (Boolean.parseBoolean(string(arguments, "resume"))) evidence.resume();
                    else evidence.pause();
                    return DeskToolResult.text(status(evidence.status()));
                }));
    }

    // ---- the answers ----

    private static String ask(Evidence evidence, ShareReading.Reader reader, Map<String, Object> arguments) throws Exception {
        List<EvidenceSubject> subjects = subjects(evidence, string(arguments, "signal"));
        Situation situation = situation(arguments);
        StringBuilder text = new StringBuilder();
        if (!string(arguments, "security").isEmpty()) {
            ShareReading share = reader.read(string(arguments, "security"), 1);
            situation = share.situation();
            text.append(share.name()).append(" ist gerade: ").append(situation.text()).append(".\n\n");
        }
        List<EvidenceReport> told = new ArrayList<>();
        for (EvidenceSubject subject : subjects) {
            text.append(record(evidence, subject, situation)).append('\n');
            evidence.closest(subject.id(), situation).ifPresent(told::add);
        }
        return text.append(status(evidence.status())).append('\n').append(limits(told)).toString();
    }

    /** What belongs under the figures of these reports, about the warrant only where there is one among them. */
    private static String limits(List<EvidenceReport> told) {
        boolean warrants = told.stream().flatMap(report -> report.outcomes().stream()).anyMatch(outcome -> outcome.warrantIfEnough().isPresent());
        return (warrants ? "Optionsschein: " + EvidenceText.WARRANT + "\n" : "") + EvidenceText.LIMITS;
    }

    private static List<EvidenceSubject> subjects(Evidence evidence, String wanted) {
        List<EvidenceSubject> found = EvidenceSearch.find(evidence.subjects(), wanted);
        if (!found.isEmpty() && found.size() <= MOST_ANSWERS) return found;
        List<EvidenceSubject> near = found.isEmpty() ? EvidenceSearch.near(evidence.subjects(), wanted) : found;
        if (near.isEmpty()) throw new IllegalArgumentException("Kein gemessenes Signal heißt „" + wanted + "“. evidence_ranking nennt, was es gibt.");
        StringBuilder text = new StringBuilder(found.isEmpty() ? "Kein gemessenes Signal heißt genau „" + wanted + "“. Ähnlich sind:"
                : "„" + wanted + "“ trifft auf " + found.size() + " Signale zu. Welches?");
        near.stream().limit(MOST_NAMED).forEach(subject -> text.append("\n  ").append(subject.label()).append(" [").append(subject.id()).append(']'));
        if (near.size() > MOST_NAMED) text.append("\n  und ").append(near.size() - MOST_NAMED).append(" weitere");
        throw new IllegalArgumentException(text.toString());
    }

    private static String record(Evidence evidence, EvidenceSubject subject, Situation situation) {
        StringBuilder text = new StringBuilder(subject.label()).append(" (").append(subject.family().label()).append(", übliche Lesart: ")
                .append(subject.expectation().label()).append(") [").append(subject.id()).append("]\n");
        if (!subject.rule().isEmpty()) text.append("Regel: ").append(subject.rule()).append('\n');
        Optional<EvidenceReport> found = evidence.closest(subject.id(), situation);
        if (found.isEmpty()) return text.append("Noch nicht gemessen.\n").toString();
        EvidenceReport report = found.get();
        if (!report.situation().equals(situation)) {
            text.append("In der gefragten Lage (").append(situation.text()).append(") gibt es zu wenige Fälle, daher die nächstweitere.\n");
        }
        text.append("Grundlage: ").append(EvidenceText.basis(report)).append('\n');
        text.append("Lohnt sich ein Kauf danach? ").append(EvidenceText.buyAnswer(report)).append('\n');
        for (Outcome outcome : report.outcomes()) text.append("  ").append(EvidenceText.row(report, outcome)).append('\n');
        return text.toString();
    }

    private static String share(Evidence evidence, ShareReading.Reader reader, String security, int days) throws Exception {
        ShareReading share = reader.read(security, days);
        StringBuilder text = new StringBuilder(share.name()).append(" (").append(share.isin()).append("), Stand Tagesschluss ")
                .append(DAY.format(share.newestDay())).append(". Lage: ").append(share.situation().text()).append(".\n");
        if (share.signals().isEmpty()) return text.append("Kein Signal in den letzten ").append(EvidenceText.tradingDays(days)).append('.').toString();
        List<Rated> rated = new ArrayList<>();
        for (SignalDay signal : share.signals()) {
            Optional<EvidenceSubject> subject = evidence.subject(signal.subject());
            if (subject.isEmpty()) continue;
            rated.add(new Rated(signal, subject.get(), evidence.closest(signal.subject(), share.situation()).orElse(null)));
        }
        rated.sort(Comparator.comparingInt(Rated::rank).thenComparing(one -> one.signal().day(), Comparator.reverseOrder()));
        int measurable = (int) rated.stream().filter(one -> one.rank() == 0).count();
        text.append(rated.size()).append(" Signale, davon ").append(measurable == 0 ? "keines" : String.valueOf(measurable))
                .append(" mit messbarem Unterschied zu vergleichbaren Aktien:\n");
        for (Rated one : rated) {
            text.append("  ").append(DAY.format(one.signal().day())).append(" ").append(one.subject().label()).append(" (")
                    .append(one.subject().expectation().label()).append("): ");
            if (one.report() == null) text.append("noch nicht gemessen");
            else text.append(EvidenceText.brief(one.report())).append(". ").append(EvidenceText.verdict(one.report(), one.report().headline()));
            text.append(" [").append(one.subject().id()).append("]\n");
        }
        return text.append(EvidenceText.LIMITS).toString();
    }

    private record Rated(SignalDay signal, EvidenceSubject subject, EvidenceReport report) {
        int rank() {
            if (report == null) return 3;
            return switch (report.headline().verdict()) {
                case BETTER, WORSE -> 0;
                case NO_DIFFERENCE -> 1;
                case TOO_FEW -> 2;
            };
        }
    }

    private static String ranking(Evidence evidence, Situation situation, String family, int days) {
        Optional<EvidenceFamily> only = family(family);
        if (!evidence.status().hasResults()) return "Noch nichts gemessen. " + status(evidence.status());
        held(days);
        EvidenceRanking ranking = EvidenceRanking.of(evidence, situation, days, only.map(Set::of).orElse(Set.of()));
        StringBuilder text = new StringBuilder(situation.text()).append(", ").append(days).append(days == 1 ? " Handelstag" : " Handelstage")
                .append(" nach dem Signal: ").append(ranking.rows().size()).append(" Signale geprüft, ").append(ranking.count(Verdict.BETTER))
                .append(" mit messbarem Vorteil, ").append(ranking.count(Verdict.WORSE)).append(" mit messbarem Nachteil, ")
                .append(ranking.count(Verdict.NO_DIFFERENCE)).append(" ohne messbaren Unterschied, ")
                .append(ranking.count(Verdict.TOO_FEW)).append(" mit zu wenigen Fällen.\n");
        list(text, "Messbar besser als vergleichbare Aktien", ranking.rows(Verdict.BETTER));
        list(text, "Messbar schlechter als vergleichbare Aktien", ranking.rows(Verdict.WORSE));
        return text.append(limits(ranking.rows().stream().filter(EvidenceRanking.Row::measurable).map(row -> row.report().orElseThrow()).toList())).toString();
    }

    private static void list(StringBuilder text, String title, List<EvidenceRanking.Row> chosen) {
        if (chosen.isEmpty()) return;
        text.append(title).append(":\n");
        chosen.stream().limit(LIST).forEach(row -> text.append("  ").append(row.subject().label()).append(": ")
                .append(EvidenceText.row(row.report().orElseThrow(), row.outcome().orElseThrow())).append(" [").append(row.subject().id()).append("]\n"));
        if (chosen.size() > LIST) text.append("  und ").append(chosen.size() - LIST).append(" weitere\n");
    }

    private static String found(Evidence evidence, String wanted, Situation.Market market, int days) {
        List<EvidenceSubject> subjects = subjects(evidence, wanted);
        List<SignalDay> signals = evidence.signals(market, days);
        StringBuilder text = new StringBuilder();
        for (EvidenceSubject subject : subjects) {
            List<SignalDay> hits = signals.stream().filter(signal -> signal.subject().equals(subject.id())).toList();
            text.append(subject.label()).append(", ").append(market.label()).append(": ").append(hits.isEmpty() ? "keine Aktie" : hits.size() + " Treffer").append('\n');
            for (SignalDay hit : hits.stream().limit(60).toList()) {
                text.append("  ").append(DAY.format(hit.day())).append(' ').append(hit.name()).append(" (").append(hit.isin()).append(")\n");
            }
            if (hits.size() > 60) text.append("  und ").append(hits.size() - 60).append(" weitere\n");
            evidence.closest(subject.id(), new Situation(market, null, null)).ifPresent(report ->
                    text.append("  Bisher: ").append(EvidenceText.sentence(report)).append('\n'));
        }
        return text.append(status(evidence.status())).toString();
    }

    private static String cases(Evidence evidence, ShareReading.Reader reader, Map<String, Object> arguments) throws Exception {
        List<EvidenceSubject> subjects = subjects(evidence, string(arguments, "signal"));
        Situation situation = situation(arguments);
        int days = held(number(arguments, "days", EvidenceReport.HEADLINE_DAYS, 60));
        String security = string(arguments, "security");
        ShareReading share = security.isEmpty() ? null : reader.read(security, 1);
        StringBuilder text = new StringBuilder(share == null ? situation.text() : (share.name() + " (" + share.isin() + ") " + situation.days()).strip()).append('\n');
        for (EvidenceSubject subject : subjects) {
            PastCases found = share == null ? evidence.past(subject.id(), situation, "", days) : reader.past(share.isin(), subject.id(), situation, days);
            text.append(subject.label()).append(" (").append(subject.expectation().label()).append(") [").append(subject.id()).append("]: ");
            if (found.newest().isEmpty()) {
                text.append(evidence.current() ? "kein Fall gefunden.\n" : "Gerade wird nach geänderten Regeln neu gemessen, danach sind die Fälle wieder da.\n");
                continue;
            }
            if (share == null) text.append("die neuesten Fälle, jeweils nach ").append(EvidenceText.tradingDays(days)).append(":\n");
            else text.append(EvidenceText.cases(found.newest().size())).append(". ").append(EvidenceText.counted(found, subject.expectation())).append('\n');
            found.newest().stream().limit(CASES).forEach(one -> text.append("  ").append(line(one, share == null, days)).append('\n'));
            if (found.newest().size() > CASES) text.append("  und ").append(found.newest().size() - CASES).append(" ältere\n");
        }
        text.append("Gekauft zum ersten Kurs am Tag nach dem Signal, ohne Kosten. Einzelne Fälle sind Beispiele und kein Beweis.\n");
        return text.append(status(evidence.status())).toString();
    }

    private static String line(PastCase one, boolean named, int days) {
        return DAY.format(one.day()) + (named ? " " + one.name() + " (" + one.isin() + ")" : "") + ": "
                + (one.move() == null ? "vom neuesten Handelstag" : one.passed() < days ? "bisher " + EvidenceText.percent(one.move()) + " nach " + one.passed() + " von " + days + " Tagen"
                : EvidenceText.percent(one.move())) + (one.warrant() == null ? "" : ", mit einem Optionsschein " + EvidenceText.whole(one.warrant()));
    }

    private static int held(int days) {
        if (!EvidenceReport.HOLDING_DAYS.contains(days)) throw new IllegalArgumentException("Gemessen sind 1, 5, 10, 20 und 60 Handelstage.");
        return days;
    }

    private static String status(EvidenceStatus status) {
        StringBuilder text = new StringBuilder("Stand der Messung: ").append(status.state().label());
        if (status.total() > 0) text.append(", ").append(status.done()).append(" von ").append(status.total()).append(" Aktien durchsucht");
        if (status.hasResults()) {
            text.append(". Ergebnisse vom ").append(TIME.format(status.measuredAt().atZone(ZoneId.systemDefault()))).append(" aus ")
                    .append(status.securities()).append(" Aktien, Kurse bis ").append(DAY.format(status.newestDay()));
        }
        return text.append(status.message().isEmpty() ? "." : ". " + status.message()).toString();
    }

    // ---- reading the arguments ----

    /** The situation the arguments market, trend and phase name; the same words for everybody who asks. */
    public static Situation situation(Map<String, Object> arguments) {
        return new Situation(market(string(arguments, "market")), trend(string(arguments, "trend")), phase(string(arguments, "phase")));
    }

    public static Situation.Market market(String text) {
        return switch (plain(text)) {
            case "", "alle", "all", "any" -> Situation.Market.ANY;
            case "us", "usa", "amerika", "america" -> Situation.Market.US;
            case "de", "deutschland", "germany" -> Situation.Market.GERMANY;
            case "eur", "euro", "europa", "europe" -> Situation.Market.EURO;
            default -> throw new IllegalArgumentException("Markt „" + text + "“ gibt es nicht. Es gibt: us, de, eur.");
        };
    }

    private static Situation.Trend trend(String text) {
        return switch (plain(text)) {
            case "", "any", "alle" -> Situation.Trend.ANY;
            case "up", "aufwaerts", "aufwaertstrend", "steigend" -> Situation.Trend.UP;
            case "sideways", "seitwaerts", "seitwaertstrend" -> Situation.Trend.SIDEWAYS;
            case "down", "abwaerts", "abwaertstrend", "fallend" -> Situation.Trend.DOWN;
            default -> throw new IllegalArgumentException("Trend „" + text + "“ gibt es nicht. Es gibt: up, sideways, down.");
        };
    }

    private static Situation.Phase phase(String text) {
        return switch (plain(text)) {
            case "", "any", "alle" -> Situation.Phase.ANY;
            case "rising", "steigend", "up" -> Situation.Phase.RISING;
            case "mixed", "unentschieden", "sideways" -> Situation.Phase.MIXED;
            case "falling", "fallend", "down" -> Situation.Phase.FALLING;
            default -> throw new IllegalArgumentException("Marktphase „" + text + "“ gibt es nicht. Es gibt: rising, mixed, falling.");
        };
    }

    private static Optional<EvidenceFamily> family(String text) {
        return switch (plain(text)) {
            case "", "any", "alle" -> Optional.empty();
            case "pullback", "ruecksetzer" -> Optional.of(EvidenceFamily.PULLBACK);
            case "chart", "chartmuster" -> Optional.of(EvidenceFamily.CHART_PATTERN);
            case "candle", "kerzenmuster", "kerzen" -> Optional.of(EvidenceFamily.CANDLE_PATTERN);
            case "indicator", "indikator", "indikatoren", "indikatorsignale" -> Optional.of(EvidenceFamily.INDICATOR);
            case "strategy", "strategie", "strategien" -> Optional.of(EvidenceFamily.STRATEGY);
            default -> throw new IllegalArgumentException("Gruppe „" + text + "“ gibt es nicht. Es gibt: pullback, chart, candle, indicator, strategy.");
        };
    }

    private static String plain(String text) {
        return text.toLowerCase(Locale.GERMAN).replace("ä", "ae").strip();
    }

    private static DeskTool.Parameter text(String name, String description, boolean required) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.TEXT, required);
    }

    private static DeskTool.Parameter number(String name, String description) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.NUMBER, false);
    }

    private static String string(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString().strip();
    }

    private static int number(Map<String, Object> arguments, String name, int otherwise, int most) {
        String value = string(arguments, name);
        if (value.isEmpty()) return otherwise;
        try {
            return Math.max(1, Math.min(most, (int) Double.parseDouble(value)));
        } catch (NumberFormatException noNumber) {
            throw new IllegalArgumentException(name + " muss eine Zahl sein, nicht „" + value + "“.");
        }
    }
}
