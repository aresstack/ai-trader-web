package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.workspace.PanelKind;

import java.util.List;
import java.util.Map;

/**
 * The questions offered in the empty input field of the advisor window, as short tags: a click asks. They
 * follow what the question would be about. Something attached comes first; without an attachment it is the
 * window the user worked in last. Where nothing obvious is to be asked, nothing is offered.
 */
public final class Suggestions {
    /** Kinds of attachment; a window that attaches something new names its kind here with its questions. */
    public static final String CHART_PATTERN = "Chartmuster", CANDLE_PATTERN = "Kerzenmuster", WINDOW = "Fenster",
            NEWS_ITEM = "Nachricht", INSTRUMENT = "Wertpapier", SIGNAL = "Signal", LESSON = "Lektion", CHART_EVENT = "Ereignis im Chart",
            REPORT = "Bericht", HYPOTHESIS = "Hypothese", DRAWN_TRADE = "Gezeichneter Kauf", CALCULATION = "Auswertung",
            FAILED_CALCULATION = "Abgebrochene Auswertung";

    /**
     * @param label    the tag: a few words, like a keyword
     * @param question what is sent to the advisor
     */
    public record Suggestion(String label, String question) {
    }

    private static final List<Suggestion> PATTERN = List.of(
            new Suggestion("Erklären", "Erklär mir dieses Muster: Was ist das, und was sagt es aus?"),
            new Suggestion("Wie verlässlich?", "Wie verlässlich ist dieses Muster hier, und woran sehe ich, dass es scheitert?"),
            new Suggestion("Worauf achten?", "Worauf sollte ich bei diesem Muster jetzt achten?"));

    private static final Map<String, List<Suggestion>> BY_ATTACHMENT = Map.ofEntries(
            Map.entry(CHART_PATTERN, PATTERN),
            Map.entry(CANDLE_PATTERN, PATTERN),
            Map.entry(SIGNAL, List.of(
                    new Suggestion("Lohnt sich ein Kauf?", "Lohnt sich ein Kauf nach diesem Signal? Antworte mit den gemessenen Zahlen."),
                    new Suggestion("Zahlen erklären", "Erklär mir diese Trefferquote: Was sagen die Zahlen, und wie sicher sind sie?"),
                    new Suggestion("Was ist besser?", "Welche Signale hatten in dieser Lage einen messbaren Vorteil?"))),
            Map.entry(NEWS_ITEM, List.of(
                    new Suggestion("Zusammenfassen", "Fass mir diese Nachricht kurz zusammen."),
                    new Suggestion("Was bedeutet das?", "Was bedeutet diese Nachricht für den Kurs und für mich?"))),
            Map.entry(CHART_EVENT, List.of(
                    new Suggestion("Hat es den Kurs bewegt?", "Hat dieses Ereignis den Kurs bewegt, und warum gerade so?"),
                    new Suggestion("Was bedeutet das?", "Was bedeutet dieses Ereignis für den Kurs und für mich?"))),
            Map.entry(DRAWN_TRADE, List.of(
                    new Suggestion("Ist das ein guter Kauf?", "Ist dieser Kauf gut geplant? Prüf Einstieg, Stopp, Ziel und das Papier."),
                    new Suggestion("Was spricht dagegen?", "Was spricht gegen diesen Kauf?"),
                    new Suggestion("Stopp richtig?", "Liegt der Stopp dort, wo er hingehört, oder würdest du ihn anders setzen?"))),
            Map.entry(LESSON, List.of(
                    new Suggestion("Einfacher erklären", "Erklär mir das bitte noch einmal einfacher."),
                    new Suggestion("Ein Beispiel", "Gib mir ein Beispiel mit Zahlen dazu."),
                    new Suggestion("Warum ist das wichtig?", "Warum ist das wichtig, und was passiert, wenn ich es nicht beachte?"))),
            Map.entry(REPORT, List.of(
                    new Suggestion("Einfacher erklären", "Erklär mir diesen Satz aus dem Bericht einfacher: Was heißt das?"),
                    new Suggestion("Was heißt das für mich?", "Was bedeutet dieser Satz aus dem Bericht für meine Werte?"),
                    new Suggestion("Was sagtet ihr früher?", "Was habt ihr in euren früheren Berichten dazu gesagt, und was ist eingetreten?"))),
            Map.entry(HYPOTHESIS, List.of(
                    new Suggestion("Was spricht dagegen?", "Was spricht am stärksten gegen diese Hypothese?"),
                    new Suggestion("Woran messen?", "Woran merke ich früh, dass diese Hypothese falsch ist? Schlag mir Kriterien vor, die sich an Kursen messen lassen."),
                    new Suggestion("Einfacher erklären", "Erklär mir einfach, wie es um diese Hypothese steht."))),
            Map.entry(INSTRUMENT, List.of(
                    new Suggestion("Kurz vorstellen", "Stell mir dieses Wertpapier kurz vor: Was ist das, und wie steht es gerade da?"),
                    new Suggestion("Warum bewegt es sich?", "Warum hat sich der Kurs dieses Wertpapiers zuletzt so bewegt?"),
                    new Suggestion("Worauf achten?", "Worauf sollte ich bei diesem Wertpapier jetzt achten?"))),
            Map.entry(CALCULATION, List.of(
                    new Suggestion("Einfach erklären", "Erklär mir dieses Ergebnis einfach: Was heißt es, und was fange ich damit an?"),
                    new Suggestion("Wie sicher ist das?", "Wie sicher ist dieses Ergebnis, und was spricht dagegen?"),
                    new Suggestion("Weiterrechnen", "Welche Rechnung bringt mich nach diesem Ergebnis am meisten weiter? Rechne sie gleich aus."))),
            Map.entry(FAILED_CALCULATION, List.of(
                    new Suggestion("Woran liegt es?", "Woran liegt es, dass diese Rechnung nicht fertig geworden ist? Bring sie in Ordnung und rechne sie noch einmal."))));

    private static final Map<PanelKind, List<Suggestion>> BY_VIEW = Map.ofEntries(
            view(PanelKind.CHART, "Chart erklären", "Erklär mir diesen Chart: Was sehe ich hier, und wie steht der Wert gerade da?",
                    "Muster zeigen", "Zeig mir die wichtigsten Muster in diesem Chart und erklär sie mir."),
            view(PanelKind.TIMEFRAMES, "Zeitebenen erklären", "Erklär mir, was die Zeitebenen in diesem Fenster zusammen aussagen."),
            view(PanelKind.QUOTE, "Kurs einordnen", "Ordne mir den Kurs in diesem Fenster ein: Wie steht der Wert heute da?",
                    "Wo am günstigsten?", "An welchem Handelsplatz kaufe ich den Wert in diesem Fenster gerade am günstigsten, mit allen Kosten?"),
            view(PanelKind.QUOTE_SOURCES, "Stimmt der Kurs?", "Stimmt der Kurs in diesem Fenster, oder ist er alt oder verzögert?"),
            view(PanelKind.NEWS, "Nachrichten zusammenfassen", "Fass mir die Nachrichten in diesem Fenster kurz zusammen."),
            view(PanelKind.PORTFOLIO, "Depot einschätzen", "Schau dir mein Depot an: Was fällt dir auf?",
                    "Kurse fallen?", "Was wird aus meinem Depot, wenn die Kurse um 5 % fallen? Rechne auch die Scheine mit."),
            view(PanelKind.ORDERS, "Orders durchgehen", "Geh mit mir meine offenen Orders durch: Passen Limit, Stopp und Laufzeit noch zum Kurs?"),
            view(PanelKind.WATCHLIST, "Was ist los?", "Was ist bei meinen Werten los?",
                    "Was ist günstig geworden?", "Welcher von meinen Werten ist günstig geworden, und was spricht dagegen?"),
            view(PanelKind.TODAY, "Was ist heute wichtig?", "Was ist heute wichtig für mich?",
                    "Warum bewegt sich der Markt?", "Warum steigt oder fällt der Markt heute?"),
            view(PanelKind.ALERTS, "Alarme durchgehen", "Geh mit mir meine Alarme durch: Welche sind nah dran, und welche fehlen?"),
            view(PanelKind.PULLBACKS, "Warum gefallen?", "Erklär mir, warum diese Werte gefallen sind und bei welchem sich ein genauer Blick lohnt.",
                    "Der interessanteste?", "Welcher Rücksetzer ist heute der interessanteste, und was spricht dagegen?",
                    "Fallendes Messer?", "Ist die Aktie, die ich in diesem Fenster ansehe, ein fallendes Messer, oder hat sie schon gedreht?"),
            view(PanelKind.IDEAS, "Was heute kaufen?", "Was könnte ich heute kaufen?",
                    "Position halten?", "Soll ich meine Position halten?",
                    "Was spricht dagegen?", "Was spricht gegen diese Idee?",
                    "Wer führt?", "Wer von euch dreien führt mit seinem Übungsdepot, und womit?"),
            view(PanelKind.STRATEGIES, "Signal erklären", "Welche Strategien schlagen in diesem Fenster gerade an, und wie gut waren sie hier bisher?"),
            view(PanelKind.TRADE_PLAN, "Plan mit mir ausfüllen", "Füll den Handelsplan in diesem Fenster gemeinsam mit mir aus.",
                    "Was spricht dagegen?", "Was spricht gegen diesen Handelsplan?"),
            view(PanelKind.POSITIONS, "Was ist zu tun?", "Bei welcher meiner Positionen muss ich jetzt handeln, und warum?"),
            view(PanelKind.EVALUATION, "Ergebnis erklären", "Erklär mir das Ergebnis in diesem Fenster in einfachen Worten."),
            view(PanelKind.INSIGHT, "Das Wichtigste nennen", "Was ist in eurem neuesten Tagesbericht heute für mich wirklich wichtig?",
                    "Was ist eingetreten?", "Was habt ihr in euren letzten Tagesberichten vorhergesagt, und was ist davon eingetreten?"),
            view(PanelKind.JOURNAL, "Aus Trades lernen", "Was kann ich aus meinen letzten zehn Käufen lernen?"),
            view(PanelKind.HIT_RATES, "Was taugt etwas?", "Welche Signale in diesem Fenster hatten einen messbaren Vorteil, und was davon hilft mir beim Kauf?",
                    "Welche Aktien jetzt?", "Welche Aktien zeigen gerade ein Signal, das früher messbar besser war als sonst? Prüf sie kurz und sag, was dagegen spricht."),
            view(PanelKind.LAB, "Ergebnis erklären", "Erklär mir das Ergebnis in diesem Fenster.",
                    "Wie sicher ist das?", "Wie sicher ist das Ergebnis in diesem Fenster, und was spricht dagegen?",
                    "Rechne mir etwas aus", "Such dir eine spannende Frage zu den Werten meiner Watchlist, die du mit Python ausrechnen kannst, und rechne sie aus."),
            view(PanelKind.SCHOOL, "Was als Nächstes?", "Welche Lektion bringt mich jetzt am meisten weiter?"),
            view(PanelKind.INDICES, "Markt einordnen", "Wie steht der Markt gerade da? Schau in die Marktübersicht.",
                    "Wer hat das bewegt?", "Welche Unternehmen haben den Index oder die Branche bewegt, die ich in der Marktübersicht ausgewählt habe, und warum?"),
            view(PanelKind.SECTORS, "Branchen vergleichen", "Welche Branchen laufen gerade gut und welche schlecht, und warum?"),
            view(PanelKind.MARKET_MAP, "Marktkarte erklären", "Erklär mir die Marktkarte: Was sticht heraus?"),
            view(PanelKind.EVENT_CALENDAR, "Was zählt?", "Welche Termine in diesem Kalender sind wichtig, und warum?",
                    "Wer berichtet morgen?", "Wer legt am nächsten Handelstag Quartalszahlen vor, und was davon betrifft mich?",
                    "Was ist nach Zahlen üblich?", "Was passiert bei den nächsten Quartalszahlen meiner Werte üblicherweise mit dem Kurs?"),
            view(PanelKind.WORLD, "Weltlage erklären", "Erklär mir, was die Weltlage gerade zeigt.",
                    "Auf der Kugel zeigen", "Zeig mir der Reihe nach auf der Weltkugel, wo auf der Welt gerade etwas Wichtiges passiert, und erklär mir, was es für die Börse heißt.",
                    "Was trifft meine Werte?", "Welche laufenden Vorgänge der Weltlage treffen meine Werte, wie sicher ist das, und was steckt schon im Kurs?"),
            view(PanelKind.COMPANY, "Unternehmen vorstellen", "Stell mir das Unternehmen in diesem Fenster kurz vor.",
                    "Zahlen erklären", "Erklär mir die Zahlen in diesem Fenster und wie sie sich entwickelt haben.",
                    "Analysten zusammenfassen", "Was sagen die Analysten zu diesem Unternehmen, zusammengefasst?"),
            view(PanelKind.ANALYSTS, "Analysten zusammenfassen", "Was sagen die Analysten zu diesem Unternehmen, zusammengefasst?"),
            view(PanelKind.FUNDAMENTAL_CHART, "Zahlen erklären", "Erklär mir die Zahlen in diesem Fenster und wie sie sich entwickelt haben."),
            view(PanelKind.STOCK_BRIEFING, "Überblick erklären", "Erklär mir den Aktienüberblick in diesem Fenster."),
            view(PanelKind.INSIDER_TRADES, "Insidergeschäfte einordnen", "Ordne mir die Insidergeschäfte in diesem Fenster ein."),
            view(PanelKind.DEPTH, "Markttiefe erklären", "Erklär mir, was die Markttiefe in diesem Fenster gerade zeigt.",
                    "Limit oder sofort?", "Soll ich den Wert in diesem Fenster zum aktuellen Kurs kaufen oder mit einem Limit? Schau dir das Orderbuch an."),
            view(PanelKind.TIME_AND_SALES, "Umsätze erklären", "Erklär mir, was die Umsätze in diesem Fenster gerade zeigen.",
                    "Was fällt auf?", "Gibt es heute auffällige Umsätze bei dem Wert in diesem Fenster, und was sagen sie mir?"),
            view(PanelKind.VOLATILITY, "Volatilität einordnen", "Ordne mir die Volatilität in diesem Fenster ein: Ist das gerade viel oder wenig, und was heißt das für einen Optionsschein?"),
            view(PanelKind.EXCHANGES, "Wo am günstigsten?", "Wo kaufe ich den Wert in diesem Fenster gerade am günstigsten, und was spricht gegen diesen Platz?",
                    "Wo verkaufen?", "Wo verkaufe ich den Wert in diesem Fenster gerade am besten?"),
            view(PanelKind.DATA_SOURCES, "Was fehlt mir?", "Welche Datenquellen liefern gerade nicht, was entgeht mir dadurch, und was richte ich am besten zuerst ein?"),
            view(PanelKind.SCREENER, "Treffer erklären", "Erklär mir die Treffer in diesem Screener."),
            view(PanelKind.ETF_SCREENER, "Was ist der Unterschied?", "Worin unterscheiden sich die ETFs, die in diesem Fenster nebeneinanderstehen, wirklich?",
                    "Kaufe ich doppelt?", "Stecken in den ETFs, die ich hier vergleiche, dieselben Firmen, und wie viel davon habe ich schon im Depot?",
                    "Welcher ETF wofür?", "Ich suche einen ETF. Frag mich, was ich damit vorhabe, und zeig mir dann, welche dafür infrage kommen."));

    private Suggestions() {
    }

    private static Map.Entry<PanelKind, List<Suggestion>> view(PanelKind kind, String... labelsAndQuestions) {
        List<Suggestion> list = new java.util.ArrayList<>();
        for (int at = 0; at + 1 < labelsAndQuestions.length; at += 2) {
            list.add(new Suggestion(labelsAndQuestions[at], labelsAndQuestions[at + 1]));
        }
        return Map.entry(kind, List.copyOf(list));
    }

    /** What to ask about the attachments: the questions of the one attached last. */
    public static List<Suggestion> about(List<AdvisorAttachment> attached) {
        for (int at = attached.size() - 1; at >= 0; at--) {
            List<Suggestion> found = BY_ATTACHMENT.get(attached.get(at).kind());
            if (found != null) return found;
        }
        return List.of();
    }

    /**
     * What to ask about a window: first what one asks about every such window, then what the security in it brings along,
     * then the rest. In a list the user clicked that security, so it comes before the list.
     */
    public static List<Suggestion> about(AdvisorComposer.View view) {
        List<Suggestion> all = new java.util.ArrayList<>(about(view.kind()));
        all.addAll(view.kind().instrumentBound() ? Math.min(1, all.size()) : 0, view.questions());
        return List.copyOf(all);
    }

    /** What to ask about a window of this kind; empty where nothing obvious is to be asked. */
    public static List<Suggestion> about(PanelKind kind) {
        return BY_VIEW.getOrDefault(kind, List.of());
    }
}
