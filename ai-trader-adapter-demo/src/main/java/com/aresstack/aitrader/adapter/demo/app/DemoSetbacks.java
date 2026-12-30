package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Why the invented shares fell. Every sharp fall of the American demo market (see {@link DemoUsPrices}) has a story:
 * a lowered outlook, a downgrade, a lawsuit, tariffs, new shares, a merger that came to nothing, a change at the top,
 * insiders who sell, disappointing figures. The kinds take turns, so the falls of a week show most of them, and now and
 * then a fall has no story at all, as in real life. Shares that pay well also go ex dividend once a quarter.
 *
 * <p>A story depends on the share and the day alone. Only the one German share that falls on every "today" of the demo
 * ({@link DemoPullback}) has its story on that day. Nothing here is a real company or a real event.
 */
public final class DemoSetbacks {
    /** Every id of a story begins with it; {@link DemoNews} opens the text to such an id. */
    static final String PREFIX = "DEMO-S-";

    /**
     * @param id       the same in the list of news and in the radar
     * @param company  the company that fell
     * @param day      the trading day of the fall
     * @param at       when it was reported: the evening before or before the opening
     * @param headline as a news agency would write it
     * @param text     what the report says
     */
    public record Story(String id, DemoCompanies.Company company, LocalDate day, Instant at, String headline, String text) { }

    /** @param amount per share, in the currency of the share */
    public record ExDay(LocalDate day, double amount) { }

    /** From here on a fall is sharp and nearly always has a reason. */
    private static final double SHARP = -0.048;
    /** Smaller moves are the usual up and down. */
    private static final double NOTICEABLE = -0.019;
    private static final double DISAPPOINTING = -0.01;
    /** Yield in percent from which on a quarterly dividend can be seen in the price. */
    private static final double HIGH_YIELD = 4;
    private static final ZoneId GERMANY = ZoneId.of("Europe/Berlin");

    private enum Kind {
        GUIDANCE(new String[][] {
                {"%s senkt die Prognose für das laufende Jahr", "Der Vorstand rechnet nur noch mit einem Umsatz am unteren Ende der bisherigen Spanne. Vor allem große Kunden schieben Bestellungen auf."},
                {"%s kappt den Ausblick: Kunden bestellen weniger", "Das Unternehmen erwartet für die nächsten zwei Quartale einen leicht sinkenden Umsatz. Bisher war ein Wachstum von sechs Prozent geplant."},
                {"Gewinnwarnung bei %s: Die Kosten steigen schneller als der Umsatz", "Der Gewinn wird in diesem Jahr voraussichtlich ein Fünftel niedriger ausfallen als bisher geplant."}}),
        DOWNGRADE(new String[][] {
                {"Musterbank stuft %s auf „Verkaufen“ ab", "Die Analysten halten die Aktie nach dem starken Lauf für zu teuer und sehen kaum noch Spielraum bei den Gewinnen."},
                {"%s von Demo Research Nord herabgestuft", "Die Analysten raten nur noch zum Halten. Sie erwarten, dass der Wettbewerb die Preise drückt."},
                {"Analyse-Kontor Demo senkt Kursziel für %s kräftig", "Das Haus traut der Aktie nur noch wenig zu und verweist auf die schwächere Nachfrage in den letzten Wochen."}}),
        LEGAL(new String[][] {
                {"Aufsichtsbehörde leitet Ermittlungen gegen %s ein", "Die Behörde prüft, ob das Unternehmen Risiken zu spät gemeldet hat. Das Unternehmen will mit ihr zusammenarbeiten."},
                {"Sammelklage gegen %s: Kunden verlangen Schadenersatz", "Die Kläger werfen dem Unternehmen zu hohe Gebühren vor. Ein Termin vor Gericht steht noch nicht fest."},
                {"%s startet Rückruf wegen Sicherheitsmängeln", "Betroffen sind Produkte aus zwei Baujahren. Was der Rückruf kostet, will das Unternehmen in den nächsten Wochen mitteilen."}}),
        POLITICS(new String[][] {
                {"Neue Zölle treffen %s besonders hart", "Ein großer Teil der Vorprodukte kommt aus dem Ausland. Ob das Unternehmen die höheren Kosten weitergeben kann, ist offen."},
                {"Strafzölle angekündigt: %s erwartet höhere Kosten", "Die Zölle sollen in vier Wochen in Kraft treten. Das Unternehmen prüft, Lieferanten zu wechseln."},
                {"Exportbeschränkungen: %s darf einen Großkunden nicht mehr beliefern", "Auf den Kunden entfielen zuletzt rund sieben Prozent des Umsatzes. Das Unternehmen will eine Ausnahme beantragen."}}),
        CAPITAL(new String[][] {
                {"%s kündigt eine Kapitalerhöhung an", "Die Zahl der Aktien steigt um rund acht Prozent. Mit dem Geld will das Unternehmen Schulden zurückzahlen."},
                {"%s platziert neue Aktien mit Abschlag", "Die neuen Aktien gingen gut fünf Prozent unter dem letzten Kurs an große Anleger. Der Erlös fließt in ein neues Werk."},
                {"%s begibt Wandelanleihe über 900 Millionen Dollar", "Wird die Anleihe später in Aktien getauscht, verteilt sich der Gewinn auf mehr Stücke."}}),
        DEAL(new String[][] {
                {"Übernahme von %s durch Wettbewerber geplatzt", "Die beiden Unternehmen konnten sich nicht auf einen Preis einigen. Der Aufschlag, den Anleger bezahlt hatten, ist damit weg."},
                {"Kartellamt untersagt Fusion von %s mit einem Konkurrenten", "Die Behörde fürchtet höhere Preise für Kunden. Das Unternehmen prüft, ob es vor Gericht zieht."},
                {"Käufer zieht Angebot zurück: Übernahme von %s vom Tisch", "Der Käufer begründet den Schritt mit der Prüfung der Bücher. Einzelheiten nannte er nicht."}}),
        MANAGEMENT(new String[][] {
                {"Vorstandschef von %s tritt überraschend zurück", "Der Aufsichtsrat hat noch keinen Nachfolger gefunden. Bis dahin führt der Finanzvorstand das Unternehmen."},
                {"Finanzchef verlässt %s nach nur einem Jahr", "Er geht auf eigenen Wunsch. Für Anleger kommt der Wechsel kurz vor den nächsten Zahlen."}}),
        INSIDER(new String[][] {
                {"Vorstand von %s verkauft Aktien für 38 Millionen Dollar", "Es ist der größte Verkauf aus der Führung seit drei Jahren. Gründe muss er nicht nennen."},
                {"Insiderverkäufe bei %s: Zwei Vorstände trennen sich von Aktien", "Beide verkauften innerhalb einer Woche. Zusammen halten sie noch ein Prozent des Unternehmens."}}),
        EARNINGS(new String[][] {
                {"%s verfehlt die Erwartungen: Gewinn sinkt im Quartal", "Der Gewinn je Aktie lag unter dem, was Analysten erwartet hatten. Der Umsatz blieb fast unverändert."},
                {"%s enttäuscht mit Quartalszahlen", "Vor allem das Geschäft mit Neukunden lief schwächer. Den Ausblick bestätigte das Unternehmen."},
                {"%s: Quartalsumsatz bleibt unter den Erwartungen", "Der Umsatz stieg nur um zwei Prozent. Analysten hatten mit gut vier Prozent gerechnet."}}),
        /** Something was reported, but it explains nothing. */
        REPORT(new String[][] {
                {"%s stellt auf der Branchenmesse neue Produkte vor", "Die Produkte kommen im Herbst in den Handel. Zu Umsatzzielen äußerte sich das Unternehmen nicht."},
                {"%s eröffnet neues Forschungszentrum", "In dem Zentrum sollen einmal 400 Menschen arbeiten. Der Bau dauerte zwei Jahre."}});

        private final String[][] stories;

        Kind(String[][] stories) {
            this.stories = stories;
        }
    }

    /** Sharp falls take turns through these; null is a fall nobody can explain. */
    private static final Kind[] SHARP_FALLS = {Kind.GUIDANCE, Kind.DOWNGRADE, Kind.LEGAL, Kind.POLITICS, Kind.CAPITAL, Kind.DEAL, Kind.MANAGEMENT, null, Kind.INSIDER};
    /** What may lie behind a smaller fall; most have nothing. */
    private static final Kind[] SMALLER_FALLS = {Kind.DOWNGRADE, null, Kind.INSIDER, null, Kind.REPORT, null, Kind.POLITICS, null, null};
    private static final Kind[] GERMAN_FALLS = {Kind.GUIDANCE, Kind.DOWNGRADE, Kind.CAPITAL, Kind.LEGAL};

    /** Stories of the American market by trading day. */
    private static final Map<LocalDate, List<Story>> AMERICAN = new ConcurrentHashMap<>();

    private final Clock clock;

    public DemoSetbacks(Clock clock) {
        this.clock = clock;
    }

    /** What had been reported by now about one company in this time, the oldest first. */
    public List<Story> about(String isin, Instant from, Instant until) {
        return between(from, until).stream().filter(story -> story.company().isin().equals(isin)).toList();
    }

    /** What had been reported by now about all companies in this time, the oldest first. */
    public List<Story> between(Instant from, Instant until) {
        Instant now = clock.instant();
        Instant last = until.isAfter(now) ? now : until;
        List<Story> found = new ArrayList<>();
        if (from.isAfter(last)) return found;
        // A story comes at most some days before its trading day, over a long weekend.
        LocalDate first = from.atZone(DemoUsPrices.ZONE).toLocalDate(), end = last.atZone(DemoUsPrices.ZONE).toLocalDate().plusDays(5);
        for (LocalDate day = first; !day.isAfter(end); day = day.plusDays(1)) if (DemoUsPrices.tradingDay(day)) found.addAll(american(day));
        german(now).ifPresent(found::add);
        found.removeIf(story -> story.at().isBefore(from) || story.at().isAfter(last));
        found.sort(Comparator.comparing(Story::at));
        return found;
    }

    /** The story with this id, whenever it was; empty for any other id. */
    static Optional<Story> byId(String id) {
        // DEMO-S-<symbol>-<yyyy-mm-dd>
        if (id == null || !id.startsWith(PREFIX) || id.length() < PREFIX.length() + 12) return Optional.empty();
        try {
            LocalDate day = LocalDate.parse(id.substring(id.length() - 10));
            String symbol = id.substring(PREFIX.length(), id.length() - 11);
            DemoCompanies.Company company = DemoCompanies.bySymbol(symbol).orElse(null);
            if (company == null) return Optional.empty();
            if (company.instrument().id().equals(DemoPullback.INSTRUMENT_ID)) return Optional.of(german(company, day));
            return !DemoUsPrices.tradingDay(day) || day.isBefore(DemoUsPrices.START.plusDays(5)) ? Optional.empty()
                    : american(day).stream().filter(story -> story.id().equals(id)).findFirst();
        } catch (java.time.DateTimeException noDay) {
            return Optional.empty();
        }
    }

    // ── America ─────────────────────────────────────────────────

    private record Move(DemoUsCompanies.Share share, double change) { }

    private static List<Story> american(LocalDate day) {
        return AMERICAN.computeIfAbsent(day, DemoSetbacks::tell);
    }

    private static List<Story> tell(LocalDate day) {
        LocalDate before = day.minusDays(1);
        while (!DemoUsPrices.tradingDay(before)) before = before.minusDays(1);
        List<Move> falls = new ArrayList<>();
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            List<DemoMarket.Course.Day> days = DemoUsPrices.course(share).days(before, day);
            if (days.size() < 2) continue;
            double change = days.getLast().close() / days.getFirst().close() - 1;
            if (change <= DISAPPOINTING) falls.add(new Move(share, change));
        }
        falls.sort(Comparator.comparingDouble(Move::change));
        List<Story> stories = new ArrayList<>();
        int sharp = 0;
        for (Move fall : falls) {
            Kind kind;
            int chance = chance(fall.share(), day);
            if (!DemoUsPrices.reports(fall.share(), day, day).isEmpty()) kind = Kind.EARNINGS;
            else if (fall.change() <= SHARP) kind = SHARP_FALLS[Math.floorMod(2 * number(day) + sharp++, SHARP_FALLS.length)];
            else if (fall.change() <= NOTICEABLE) kind = SMALLER_FALLS[chance % SMALLER_FALLS.length];
            else kind = null;
            if (kind == null) continue;
            // Half of it comes after the close of the day before, half before the opening.
            Instant at = chance % 2 == 0 ? before.atTime(LocalTime.of(16, 5)).plusMinutes(chance % 170).atZone(DemoUsPrices.ZONE).toInstant()
                    : day.atTime(LocalTime.of(6, 40)).plusMinutes(chance % 150).atZone(DemoUsPrices.ZONE).toInstant();
            stories.add(story(fall.share().company(), day, at, kind, chance));
        }
        return List.copyOf(stories);
    }

    /** Counts trading days closely enough to let the kinds take turns. */
    private static int number(LocalDate day) {
        long weeks = Math.floorDiv(day.toEpochDay() + 3, 7);
        return (int) (weeks * 5 + day.getDayOfWeek().getValue());
    }

    private static int chance(DemoUsCompanies.Share share, LocalDate day) {
        long mixed = (share.company().instrument().symbol().hashCode() * 31L + day.toEpochDay()) * 0x9E3779B97F4A7C15L;
        return (int) (mixed >>> 40) & 0xFFFF;
    }

    private static Story story(DemoCompanies.Company company, LocalDate day, Instant at, Kind kind, int chance) {
        String[] told = kind.stories[chance / 7 % kind.stories.length];
        return new Story(PREFIX + company.instrument().symbol() + "-" + day, company, day, at, told[0].formatted(company.instrument().name()), told[1]);
    }

    // ── The German share that falls today ───────────────────────

    private static Optional<Story> german(Instant now) {
        LocalDate day = now.atZone(GERMANY).toLocalDate();
        while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) day = day.minusDays(1);
        LocalDate fell = day;
        return DemoCompanies.byInstrumentId(DemoPullback.INSTRUMENT_ID).map(company -> german(company, fell));
    }

    private static Story german(DemoCompanies.Company company, LocalDate day) {
        int number = number(day);
        return story(company, day, day.atTime(LocalTime.of(7, 35)).atZone(GERMANY).toInstant(), GERMAN_FALLS[number % GERMAN_FALLS.length], number);
    }

    // ── Dividends ───────────────────────────────────────────────

    /**
     * The days on which a share trades without its dividend, both ends included. Of each quarter it is the day on which
     * the price came down by about that much, so that the demo has falls that are none.
     */
    public static List<ExDay> dividends(String isin, LocalDate from, LocalDate to) {
        DemoUsCompanies.Share share = DemoUsCompanies.byIsin(isin).orElse(null);
        if (share == null || share.yield() < HIGH_YIELD || from.isAfter(to)) return List.of();
        List<ExDay> days = new ArrayList<>();
        for (LocalDate quarter = LocalDate.of(from.getYear(), (from.getMonthValue() - 1) / 3 * 3 + 1, 1); !quarter.isAfter(to); quarter = quarter.plusMonths(3)) {
            exDay(share, quarter).filter(day -> !day.day().isBefore(from) && !day.day().isAfter(to)).ifPresent(days::add);
        }
        return days;
    }

    private static Optional<ExDay> exDay(DemoUsCompanies.Share share, LocalDate quarter) {
        double amount = Math.round(share.dividend(quarter.getYear()).doubleValue() / 4 * 100) / 100.0;
        List<DemoMarket.Course.Day> days = DemoUsPrices.course(share).days(quarter.minusDays(6), quarter.plusMonths(3).minusDays(1));
        ExDay best = null;
        double nearest = Double.MAX_VALUE;
        for (int i = 1; i < days.size(); i++) {
            DemoMarket.Course.Day day = days.get(i);
            if (day.day().isBefore(quarter)) continue;
            double before = days.get(i - 1).close();
            double away = Math.abs(day.close() / before - 1 + amount / before);
            if (away >= nearest || !DemoUsPrices.reports(share, day.day(), day.day()).isEmpty()) continue;
            nearest = away;
            best = new ExDay(day.day(), amount);
        }
        return Optional.ofNullable(best);
    }
}
