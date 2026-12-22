package demo.ui.fx.trading;

import com.aresstack.aitrader.analysis.research.sectors.RelativePerformance.Comparison;
import com.aresstack.aitrader.analysis.research.sectors.SectorComparison;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.insider.InsiderSummary;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.trading.PlanObservation.Candidate;
import demo.ui.fx.trading.PlanObservation.Kind;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What the research windows currently know about a plan's underlying, in the form the plan can
 * record: dates from the event calendar, the insider reports of the last 90 days and the distance
 * to the industry. It only reads what those features already hold or load themselves; a missing
 * feature or a failing source yields no candidate and never an invented one.
 */
final class PlanObservationSources {
    static final int INSIDER_DAYS = 90;
    private static final int EVENT_LOOK_BACK_DAYS = 7;
    private static final int MAX_EVENTS = 8;

    private final ResearchServices research;
    private final Clock clock;

    PlanObservationSources(ResearchServices research, Clock clock) {
        this.research = research;
        this.clock = clock;
    }

    /**
     * Blocking: the insider source may be asked.
     *
     * @param recordedKeys keys of what the plan already holds; such events are looked up however old or many they are
     */
    List<Candidate> candidates(InstrumentRef underlying, Instrument instrument, Set<String> recordedKeys) {
        List<Candidate> found = new ArrayList<>();
        SymbolMatch symbol = symbol(instrument);
        guarded(() -> events(underlying, instrument, symbol, recordedKeys, found));
        guarded(() -> insiders(instrument, found));
        guarded(() -> sector(instrument, symbol, found));
        return found;
    }

    private static void guarded(Runnable source) {
        try {
            source.run();
        } catch (RuntimeException unavailable) {
            // One source failing must not hide what the others know.
        }
    }

    private SymbolMatch symbol(Instrument instrument) {
        if (instrument == null) return SymbolMatch.none("");
        try {
            SymbolMatch match = research.find(SymbolLookup.class).map(lookup -> lookup.symbolOf(instrument)).orElse(null);
            return match == null ? SymbolMatch.none("") : match;
        } catch (RuntimeException unavailable) {
            return SymbolMatch.none("");
        }
    }

    private void events(InstrumentRef underlying, Instrument instrument, SymbolMatch symbol, Set<String> recordedKeys,
                        List<Candidate> found) {
        EventCalendar calendar = research.find(EventCalendar.class).orElse(null);
        if (calendar == null) return;
        String isin = underlying.isin().isEmpty() ? null : underlying.isin();
        String ticker = symbol.known() ? symbol.symbol() : instrument == null || instrument.symbol() == null || instrument.symbol().isBlank()
                ? null : instrument.symbol();
        if (isin == null && ticker == null) return;
        LocalDate from = LocalDate.now(clock).minusDays(EVENT_LOOK_BACK_DAYS);
        List<CalendarEntry> entries = calendar.eventsOf(EventSubject.company(ticker, isin, underlying.name())).stream()
                .sorted(Comparator.comparing((CalendarEntry entry) -> entry.timing().dated() ? entry.timing().date() : LocalDate.MAX))
                .toList();
        // What the plan holds is followed however old it is; the window and the limit only bound what is newly offered.
        Set<String> used = new LinkedHashSet<>();
        List<CalendarEntry> fresh = new ArrayList<>();
        for (CalendarEntry entry : entries) {
            String key = eventKey(entry);
            if (recordedKeys.contains(key) && used.add(key)) found.add(event(entry, key));
            else fresh.add(entry);
        }
        int offered = 0;
        for (CalendarEntry entry : fresh) {
            // An event recorded before its date was known keeps its identity once the date is there.
            String undated = undatedKey(entry);
            if (recordedKeys.contains(undated) && used.add(undated)) {
                found.add(event(entry, undated));
                continue;
            }
            if (entry.timing().dated() && entry.timing().date().isBefore(from)) continue;
            if (offered++ < MAX_EVENTS) found.add(event(entry, eventKey(entry)));
        }
    }

    static Candidate event(CalendarEntry entry) {
        return event(entry, eventKey(entry));
    }

    private static Candidate event(CalendarEntry entry, String key) {
        String known = timing(entry.timing()) + ", " + entry.status().label();
        String text = entry.kind().label() + (entry.period() == null || entry.period().isBlank() ? "" : " " + entry.period())
                + (entry.subject() == null ? "" : " · " + entry.subject().display());
        return new Candidate(Kind.EVENT, key, text, entry.source() == null ? "" : entry.source().name(),
                entry.source() == null ? null : entry.source().observedAt(), known, known);
    }

    /**
     * Identity of an event that survives a restart: the calendar numbers its entries anew when it
     * is rebuilt, so the plan remembers what the event is, not which number it had.
     */
    static String eventKey(CalendarEntry entry) {
        if (entry.period() != null && !entry.period().isBlank()) return eventPrefix(entry) + entry.period();
        if (entry.firstKnown() == null || !entry.firstKnown().dated()) return undatedKey(entry);
        return eventPrefix(entry) + entry.firstKnown().date();
    }

    /** The key of an event first seen without a date and without a reporting period. */
    private static String undatedKey(CalendarEntry entry) {
        return eventPrefix(entry) + "?";
    }

    private static String eventPrefix(CalendarEntry entry) {
        String subject = entry.subject() == null ? "" : !entry.subject().isin().isEmpty() ? entry.subject().isin() : entry.subject().display();
        return "event:" + entry.kind().name() + "|" + subject + "|";
    }

    private static String timing(EventTiming timing) {
        if (!timing.dated()) return timing.rawText() == null || timing.rawText().isBlank() ? "Datum unbekannt" : timing.rawText();
        String day = TradingText.date(timing.date());
        if (timing.exactTime() != null) return day + " " + timing.exactTime() + " Uhr";
        return timing.phase() == null ? day : day + " " + timing.phase().label();
    }

    private void insiders(Instrument instrument, List<Candidate> found) {
        InsiderTrades trades = research.find(InsiderTrades.class).orElse(null);
        if (trades == null || instrument == null) return;
        InsiderTrades.Result result = trades.load(instrument, false);
        if (result.ledger().lines().isEmpty()) return;
        LocalDate today = LocalDate.now(clock);
        InsiderSummary summary = result.ledger().summary(today.minusDays(INSIDER_DAYS), today, clock.instant());
        String text = insiderText(summary);
        // The counts alone can stay equal while reports come, go or are corrected, so the reports themselves count.
        List<String> reports = new ArrayList<>();
        result.ledger().records(clock.instant()).forEach(record -> reports.add(String.valueOf(record.current())));
        java.util.Collections.sort(reports);
        String state = text + "|" + Integer.toHexString(reports.hashCode());
        found.add(new Candidate(Kind.INSIDER, "insider:" + result.symbol().symbol(), text, result.source(),
                result.state() == null ? null : result.state().asOf(), "", state));
    }

    static String insiderText(InsiderSummary summary) {
        List<String> parts = new ArrayList<>();
        if (summary.purchases() > 0) parts.add(summary.purchases() + " Käufe von " + summary.buyers().size() + " Personen");
        if (summary.sales() > 0) parts.add(summary.sales() + " Verkäufe von " + summary.sellers().size() + " Personen");
        if (summary.plannedSales() > 0) parts.add(summary.plannedSales() + " geplante Verkäufe");
        if (summary.optionExercises() > 0) parts.add(summary.optionExercises() + " Optionsausübungen");
        if (summary.grants() > 0) parts.add(summary.grants() + " Zuteilungen");
        if (summary.other() + summary.unknown() > 0) parts.add((summary.other() + summary.unknown()) + " sonstige oder unklare");
        return "Letzte " + INSIDER_DAYS + " Tage: " + (parts.isEmpty() ? "keine Meldungen" : String.join(", ", parts));
    }

    private void sector(Instrument instrument, SymbolMatch symbol, List<Candidate> found) {
        SectorBoards boards = research.find(SectorBoards.class).orElse(null);
        if (boards == null) return;
        Set<String> tickers = new LinkedHashSet<>();
        if (symbol.known()) tickers.add(symbol.symbol());
        if (instrument != null && instrument.symbol() != null && !instrument.symbol().isBlank()) tickers.add(instrument.symbol());
        for (MarketUniverse universe : boards.universes()) {
            Optional<SectorBoard> board = boards.view(universe).current();
            if (board.isEmpty()) continue;
            for (String ticker : tickers) {
                Optional<Candidate> candidate = sector(board.get(), ticker);
                if (candidate.isPresent()) {
                    found.add(candidate.get());
                    return;
                }
            }
        }
    }

    /** The distance to the industry over a week; day and month are named next to it when comparable. */
    static Optional<Candidate> sector(SectorBoard board, String ticker) {
        Optional<SectorComparison.StockView> week = SectorComparison.stock(board, ticker, ReturnPeriod.WEEK);
        if (week.isEmpty()) return Optional.empty();
        Optional<BigDecimal> gap = week.get().vsIndustry().points();
        if (gap.isEmpty()) return Optional.empty();
        String industry = week.get().stock().industry() == null ? "Branche" : week.get().stock().industry();
        StringBuilder text = new StringBuilder("Abstand zu " + industry + ": " + points(gap.get()) + " über " + ReturnPeriod.WEEK.label());
        for (ReturnPeriod period : List.of(ReturnPeriod.DAY, ReturnPeriod.MONTH)) {
            SectorComparison.stock(board, ticker, period).map(SectorComparison.StockView::vsIndustry).flatMap(Comparison::points)
                    .ifPresent(value -> text.append(", ").append(points(value)).append(" über ").append(period.label()));
        }
        String state = gap.get().toPlainString();
        return Optional.of(new Candidate(Kind.SECTOR, "sector:" + ticker, text.toString(), board.source(), board.asOf(), "", state));
    }

    static String points(BigDecimal value) {
        String number = TradingText.number(value.abs(), 1);
        return (value.signum() < 0 ? "−" : "+") + number + " PP";
    }

    /**
     * Whether the thing looks different from what was last noted. The distance to the industry
     * moves every day; it counts once it is a whole percentage point away from the last noted value.
     */
    static boolean differs(PlanObservation recorded, Candidate now) {
        String last = recorded.latestState();
        if (recorded.kind() == Kind.SECTOR) {
            try {
                return new BigDecimal(now.state()).subtract(new BigDecimal(last)).abs().compareTo(BigDecimal.ONE) >= 0;
            } catch (NumberFormatException unreadable) {
                return !now.state().equals(last);
            }
        }
        return !now.state().equals(last);
    }

    /** What to tell the user when the thing observed then looks different now. */
    static String changeText(PlanObservation recorded, Candidate now) {
        return switch (recorded.kind()) {
            case EVENT -> "Termin jetzt: " + now.knownDate() + " (bei der Planung: " + recorded.knownDate() + ")";
            case SECTOR -> "Jetzt: " + now.text();
            case INSIDER -> "Meldungen neu oder berichtigt. Jetzt: " + now.text();
            default -> "Jetzt: " + now.text();
        };
    }

}
