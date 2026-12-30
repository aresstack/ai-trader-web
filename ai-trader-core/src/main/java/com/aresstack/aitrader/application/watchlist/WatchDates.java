package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.UpcomingDates;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * The dates of watched companies: their figures and the first day without the dividend. The calendar is asked once per
 * company and again when it has learned something new, never while a list is drawn.
 */
public final class WatchDates implements WatchHints.Source {
    private static final Set<EventKind> KINDS = Set.of(EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND, EventKind.DIVIDEND_PAYMENT,
            EventKind.GENERAL_MEETING);
    /** Far enough for the report after the next one, back far enough for a long weekend. */
    private static final int DAYS_AHEAD = 200;
    private static final int DAYS_BACK = 6;
    /** From this many days before it on a report is worth a hint. */
    private static final int DAYS_BEFORE = 5;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    private final EventCalendar calendar;
    private final Executor worker;
    private final Map<String, List<CalendarEntry>> known = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile List<WatchlistEntry> followed = List.of();
    private volatile LocalDate day;
    private boolean asking;
    private boolean again;

    public WatchDates(EventCalendar calendar, Executor worker) {
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.worker = worker;
        calendar.onChange(changes -> ask(true));
    }

    @Override public void follow(List<WatchlistEntry> entries) {
        followed = entries;
        boolean missing = entries.stream().map(Watched::key).anyMatch(key -> !known.containsKey(key));
        if (missing || !today().equals(day)) ask(!today().equals(day));
    }

    private LocalDate today() {
        return calendar.clock().instant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    /** @param all also those already known, because the calendar or the day has changed */
    private void ask(boolean all) {
        if (all) known.keySet().retainAll(followed.stream().map(Watched::key).toList());
        synchronized (this) {
            again |= asking && all;
            if (asking) return;
            asking = true;
        }
        worker.execute(() -> {
            boolean everything = all;
            while (true) {
                look(everything);
                synchronized (this) {
                    if (!again) {
                        asking = false;
                        break;
                    }
                    again = false;
                    everything = true;
                }
            }
            listeners.forEach(Runnable::run);
        });
    }

    private void look(boolean all) {
        LocalDate today = today();
        day = today;
        EventQuery range = EventQuery.between(today.minusDays(DAYS_BACK), today.plusDays(DAYS_AHEAD)).ofKinds(KINDS);
        for (WatchlistEntry entry : followed) {
            String key = Watched.key(entry);
            if (!all && known.containsKey(key)) continue;
            // Only an ISIN names a company beyond doubt; the calendar finds events of a known ticker by it, too.
            known.put(key, entry.isin().isBlank() ? List.of() : calendar.entries(range.forSubjects(Set.of(key))));
        }
    }

    /** The dates of a watched company within half a year, as far as they are known. */
    public List<CalendarEntry> of(WatchlistEntry entry) {
        return known.getOrDefault(Watched.key(entry), List.of());
    }

    /** Whether the calendar has been asked about a company, so that no date means that there is none. */
    public boolean asked(WatchlistEntry entry) {
        return known.containsKey(Watched.key(entry));
    }

    /** The next one, for a column and for sorting. */
    public Optional<NextDate> next(WatchlistEntry entry, ZonedDateTime now) {
        LocalDate today = now.toLocalDate();
        return UpcomingDates.of(of(entry), List.of(), today).dates().stream().findFirst().map(date -> new NextDate(date.day(),
                name(date.kind()) + " " + near(date.day(), today), sentence(date, today)));
    }

    /** All that are ahead, one of each kind, in whole sentences. */
    public List<NextDate> upcoming(WatchlistEntry entry, ZonedDateTime now) {
        LocalDate today = now.toLocalDate();
        return UpcomingDates.of(of(entry), List.of(), today).dates().stream()
                .map(date -> new NextDate(date.day(), name(date.kind()) + " " + near(date.day(), today), sentence(date, today))).toList();
    }

    private static String name(EventKind kind) {
        return switch (kind) {
            case EARNINGS_RELEASE -> "Zahlen";
            case EX_DIVIDEND, DIVIDEND_PAYMENT -> "Dividende";
            case GENERAL_MEETING -> "Hauptversammlung";
            default -> kind.label();
        };
    }

    private static String near(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, day);
        return days < 3 ? BriefingText.until(day, today) : BriefingText.shortDay(day);
    }

    private static String sentence(UpcomingDates.Date date, LocalDate today) {
        String what = switch (date.kind()) {
            case EARNINGS_RELEASE -> "Quartalszahlen";
            case EX_DIVIDEND -> "Erster Tag ohne Dividende";
            case DIVIDEND_PAYMENT -> "Dividendenzahlung";
            case GENERAL_MEETING -> "Hauptversammlung";
            default -> date.kind().label();
        };
        String distance = ChronoUnit.DAYS.between(today, date.day()) > 2 ? " (" + BriefingText.until(date.day(), today) + ")" : "";
        return what + " " + (date.estimated() ? "" : "am ") + date.when(today) + distance + (date.detail().isEmpty() ? "" : ", " + date.detail()) + ".";
    }

    // --- Hints -----------------------------------------------------------------------------------

    @Override public List<WatchHint> hints(Watched value) {
        List<WatchHint> hints = new ArrayList<>();
        for (CalendarEntry entry : of(value.entry())) {
            if (!entry.timing().dated()) continue;
            if (entry.kind() == EventKind.EARNINGS_RELEASE) report(entry, value).ifPresent(hints::add);
            else if (entry.kind() == EventKind.EX_DIVIDEND) dividend(entry, value).ifPresent(hints::add);
        }
        return hints;
    }

    /** The overview of the share tells the date together with what was expected and how the price took the last ones. */
    private static WatchHint hint(int rank, String text, String detail, Watched value) {
        return new WatchHint(rank, WatchHint.Symbol.DATE, text, detail,
                WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.STOCK_BRIEFING, value.instrument(), value.entry().listing()));
    }

    private static Optional<WatchHint> report(CalendarEntry entry, Watched value) {
        EventTiming timing = entry.timing();
        ZonedDateTime now = value.now();
        LocalDate today = now.withZoneSameInstant(timing.marketZone()).toLocalDate();
        long days = ChronoUnit.DAYS.between(today, timing.date());
        if (released(entry, now)) {
            return answering(entry, value) ? Optional.of(hint(WatchHint.TODAY + 8, outcome(entry, today), releasedDetail(entry, today), value)) : Optional.empty();
        }
        String detail = detail(entry, today);
        if (days == 0) return Optional.of(hint(WatchHint.TODAY + 6, "Zahlen " + today(timing, now.getZone()), detail, value));
        if (days == 1) {
            boolean evening = timing.phase() == MarketPhase.AFTER_CLOSE;
            return Optional.of(hint(WatchHint.LOOK + 8, "Zahlen morgen" + (evening ? " Abend" : ""), detail, value));
        }
        if (days < 0 || days > DAYS_BEFORE) return Optional.empty();
        return Optional.of(hint(WatchHint.SOON + 6, "Zahlen am " + timing.date().getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN), detail, value));
    }

    /** Whether the figures are out: they are documented, or the time they were announced for has passed. */
    private static boolean released(CalendarEntry entry, ZonedDateTime now) {
        if (entry.details() instanceof EventDetails.Earnings earnings && earnings.epsActual() != null) return true;
        return entry.timing().window().map(window -> window.latest().isBefore(now.toInstant())).orElse(false);
    }

    /**
     * Whether the session of the shown price is the one that answers these figures: the next one for figures after the close,
     * else that of the same day.
     */
    static boolean answering(CalendarEntry entry, Watched value) {
        LocalDate session = value.session();
        LocalDate day = entry.timing().date();
        if (day.equals(session)) return true;
        return entry.timing().phase() == MarketPhase.AFTER_CLOSE && VenueHours.of(null, value.entry().listing()).before(session).equals(day);
    }

    /** The report the price of this session answers, if there is one. */
    public Optional<CalendarEntry> answered(Watched value) {
        return of(value.entry()).stream().filter(entry -> entry.kind() == EventKind.EARNINGS_RELEASE && entry.timing().dated())
                .filter(entry -> released(entry, value.now()) && answering(entry, value)).findFirst();
    }

    /** "heute Abend", "um 22:05" or "heute vor 15:30": what the user can plan with. */
    private static String today(EventTiming timing, ZoneId zone) {
        Optional<ZonedDateTime> exact = timing.exactIn(zone);
        if (exact.isPresent()) return "heute um " + CLOCK.format(exact.get());
        return switch (timing.phase()) {
            case AFTER_CLOSE -> "heute Abend";
            case BEFORE_OPEN -> "heute vor " + timing.window().map(window -> CLOCK.format(window.latest().atZone(zone))).orElse("Handelsbeginn");
            default -> "heute";
        };
    }

    private static String outcome(CalendarEntry entry, LocalDate today) {
        Optional<BigDecimal> surprise = entry.details() instanceof EventDetails.Earnings earnings ? earnings.epsSurprise() : Optional.empty();
        if (surprise.isPresent()) {
            return switch (surprise.get().signum()) {
                case 1 -> "Zahlen über Erwartung";
                case -1 -> "Zahlen unter Erwartung";
                default -> "Zahlen wie erwartet";
            };
        }
        return "Zahlen von " + BriefingText.session(entry.timing().date(), today).replace("am ", "");
    }

    private static String releasedDetail(CalendarEntry entry, LocalDate today) {
        String text = "Quartalszahlen " + BriefingText.session(entry.timing().date(), today)
                + (entry.timing().phase().known() ? " " + entry.timing().phase().label() : "");
        if (entry.details() instanceof EventDetails.Earnings earnings && earnings.epsActual() != null) {
            text += ": Gewinn je Aktie " + BriefingText.price(earnings.epsActual(), earnings.currency());
            if (earnings.epsEstimate() != null) text += ", erwartet waren " + BriefingText.price(earnings.epsEstimate(), earnings.currency());
        }
        return text + ".";
    }

    private static String detail(CalendarEntry entry, LocalDate today) {
        String text = "Quartalszahlen " + BriefingText.until(entry.timing().date(), today) + ", " + BriefingText.day(entry.timing().date(), today);
        if (entry.timing().phase().known()) text += ", " + entry.timing().phase().label();
        if (entry.details() instanceof EventDetails.Earnings earnings && earnings.epsEstimate() != null) {
            text += ". Erwartet: " + BriefingText.price(earnings.epsEstimate(), earnings.currency()) + " Gewinn je Aktie";
        }
        return text + "." + (entry.status() == EventStatus.ESTIMATED ? " Der Termin ist geschätzt." : "");
    }

    private static Optional<WatchHint> dividend(CalendarEntry entry, Watched value) {
        LocalDate today = value.now().toLocalDate();
        long days = ChronoUnit.DAYS.between(today, entry.timing().date());
        if (days < 0 || days > 1) return Optional.empty();
        BigDecimal amount = entry.details() instanceof EventDetails.Dividend dividend ? dividend.amount() : null;
        String currency = entry.details() instanceof EventDetails.Dividend dividend ? dividend.currency() : "";
        String detail = (days == 0 ? "Heute" : "Morgen") + " wird die Aktie zum ersten Mal ohne die Dividende"
                + (amount == null ? "" : " von " + BriefingText.price(amount, currency)) + " gehandelt; um so viel beginnt sie tiefer.";
        return Optional.of(hint(days == 0 ? WatchHint.LOOK - 4 : WatchHint.SOON + 4, (days == 0 ? "heute" : "morgen") + " ohne Dividende", detail, value));
    }

    @Override public Subscription onChange(Runnable changed) {
        listeners.add(changed);
        return () -> listeners.remove(changed);
    }
}
