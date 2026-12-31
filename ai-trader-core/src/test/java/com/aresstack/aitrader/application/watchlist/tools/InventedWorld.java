package com.aresstack.aitrader.application.watchlist.tools;

import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.PersonalBook;
import com.aresstack.aitrader.application.watchlist.WatchFigures;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.Watching;
import com.aresstack.aitrader.application.watchlist.WishPrices;
import com.aresstack.aitrader.application.watchlist.many.ValueLookup;
import com.aresstack.aitrader.application.watchlist.many.WrittenValue;
import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;

import static com.aresstack.aitrader.application.watchlist.Watching.d;

/** A desk with a few invented lists on it, for the tools of the advisors. */
final class InventedWorld implements WatchTools.World {
    // Numbers with a valid check digit that nobody has.
    static final Instrument CHIP = share("1", "XX000DEMO018", "Demo Chip Corp", "USD"), SOFT = share("2", "XX000DEMO026", "Demo Software AG", "EUR"),
            ORE = share("3", "XX000DEMO034", "Demo Erz SE", "EUR"), BANK = share("4", "XX000DEMO042", "Demo Bank AG", "EUR"),
            ORDINARY = share("5", "XX000DEMO059", "Demo Zwilling AG St.", "EUR"), PREFERRED = share("6", "XX000DEMO067", "Demo Zwilling AG Vz.", "EUR");

    /** What there is to say about a value apart from what the user has noted down. */
    private record Known(MarketDataSnapshot price, WatchFigures figures, NextDate next, List<WatchHint> hints) {
    }

    final List<Watchlist> lists = new ArrayList<>();
    final List<SmartList> automatic = new ArrayList<>();
    /** What the tools have done, in words. */
    final List<String> done = new ArrayList<>();
    /** The cards that offer the way back. */
    final Map<String, Runnable> cards = new LinkedHashMap<>();
    final SecurityNotes notes = new SecurityNotes(SecurityNotes.Store.inMemory(), Clock.fixed(Watching.EVENING.toInstant(), Watching.BERLIN));
    final PersonalBook book = new PersonalBook(notes, new WishPrices(WishPrices.Store.inMemory()), null, Clock.fixed(Watching.EVENING.toInstant(), Watching.BERLIN));
    private final Map<String, Known> known = new HashMap<>();
    private final DeskToolbox toolbox = new DeskToolbox();
    String standard, front;
    boolean online = true;

    InventedWorld() {
        this(Runnable::run);
    }

    InventedWorld(Executor worker) {
        new WatchTools(this, worker).register(toolbox);
        lists.add(new Watchlist("tech", "Tech", List.of(share(CHIP), share(SOFT))));
        lists.add(new Watchlist("rohstoffe", "Rohstoffe", List.of(share(ORE))));
        lists.add(new Watchlist("index", "DEMO 40", List.of(share(BANK)), new IndexWatchlistLink("DE000DEMO040", "DEMO 40", Watching.EVENING.toInstant(), Watching.EVENING.toInstant())));
    }

    private static Instrument share(String number, String isin, String name, String currency) {
        return new Instrument(number, name, "Demo", currency, isin, "DEMO0" + number, BigDecimal.ONE, List.of(), "", "Aktie");
    }

    static WatchlistEntry share(Instrument share) {
        return new WatchlistEntry(share.name(), new Listing(new ListingId(share.id() + "@DMO"), share.id(), "DMO", "Demobörse", share.currency(), BigDecimal.ONE),
                "", share.isin(), share.wkn());
    }

    /** @param closes the last closes, the newest at the end; the days before stand at the first one */
    void knows(Instrument share, String last, String before, List<String> closes, WatchHint... hints) {
        knows(share, last, before, closes, null, hints);
    }

    void knows(Instrument share, String last, String before, List<String> closes, NextDate next, WatchHint... hints) {
        MarketDataSnapshot price = new MarketDataSnapshot(share(share).listing(), "realtime", Optional.of(new MarketDataSnapshot.Quote(d(last), null, Watching.EVENING.toInstant())),
                null, null, Optional.of(d(before)), null, Optional.of(d(last)), Optional.of(d(last)), Optional.empty(), Watching.EVENING.toInstant());
        known.put(share.isin(), new Known(price, closes.isEmpty() ? null : figures(closes), next, List.of(hints)));
    }

    private static WatchFigures figures(List<String> closes) {
        List<DailyBar> bars = new ArrayList<>();
        LocalDate day = Watching.TODAY;
        for (int at = closes.size() - 1; bars.size() < 300; at--) {
            do day = day.minusDays(1); while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY);
            BigDecimal close = d(closes.get(Math.max(0, at)));
            bars.addFirst(new DailyBar(day, close, close, close, close, d("1000")));
        }
        return WatchFigures.of(bars, List.of(), Watching.EVENING.toInstant()).orElseThrow();
    }

    String call(String tool, Object... arguments) {
        Map<String, Object> given = new LinkedHashMap<>();
        for (int at = 0; at < arguments.length; at += 2) given.put((String) arguments[at], arguments[at + 1]);
        DeskTool found = toolbox.find(tool).orElseThrow();
        try {
            return ((DeskToolResult.Text) found.call(given)).text();
        } catch (RuntimeException refused) {
            throw refused;
        } catch (Exception broken) {
            throw new IllegalStateException(broken);
        }
    }

    // ── What the tools ask ─────────────────────────────────────

    @Override public List<NamedList> lists() {
        List<NamedList> all = new ArrayList<>(lists.stream().map(list -> NamedList.of(list, list.id().equals(standard))).toList());
        automatic.forEach(list -> all.add(NamedList.of(list)));
        return all;
    }

    @Override public Optional<String> front() {
        return Optional.ofNullable(front);
    }

    @Override public List<WatchlistEntry> filled(SmartList list) {
        return list.entries();
    }

    @Override public List<Watched> look(List<WatchlistEntry> entries) {
        return entries.stream().map(entry -> {
            Known found = known.get(entry.isin());
            return found == null ? new Watched(entry, null, null, null, book.of(entry), List.of(), Watching.EVENING)
                    : new Watched(entry, found.price(), found.figures(), found.next(), book.of(entry), found.hints(), Watching.EVENING);
        }).toList();
    }

    @Override public boolean online() {
        return online;
    }

    @Override public ValueLookup.Answer find(WrittenValue value) {
        if (!online) throw new IllegalStateException("Keine TBMX-Verbindung");
        List<Instrument> all = List.of(CHIP, SOFT, ORE, BANK, ORDINARY, PREFERRED);
        List<Instrument> numbered = all.stream().filter(share -> share.isin().equals(value.isin()) || share.wkn().equals(value.wkn())).toList();
        if (!numbered.isEmpty()) return new ValueLookup.Answer(numbered, true);
        List<Instrument> named = all.stream().filter(share -> share.name().toLowerCase().contains(value.name().toLowerCase())).toList();
        return new ValueLookup.Answer(named, named.size() == 1);
    }

    @Override public Optional<WatchlistEntry> entry(Instrument instrument) {
        return Optional.of(share(instrument));
    }

    // ── What the tools do ──────────────────────────────────────

    @Override public void add(String list, String name, List<WatchlistEntry> entries) {
        done.add((name == null ? "auf " + list : "neu " + name) + ": " + String.join(", ", entries.stream().map(entry -> (entry.grouped() ? entry.group() + "/" : "") + entry.instrumentName()).toList()));
        if (name != null) lists.add(new Watchlist(list, name, entries));
    }

    @Override public void remove(String list, List<WatchlistEntry> entries) {
        done.add("von " + list + ": " + String.join(", ", entries.stream().map(WatchlistEntry::instrumentName).toList()));
    }

    @Override public void show(String list) {
        front = list;
    }

    @Override public PersonalBook book() {
        return book;
    }

    @Override public SecurityNotes notes() {
        return notes;
    }

    @Override public void offerBack(Watched value, String done, Runnable back) {
        cards.put(value.entry().instrumentName() + ": " + done, back);
    }

    /** A list that fills itself with these values, in this order. */
    static SmartList filling(String id, String name, SmartList.Order order, int limit, WatchHint.Symbol reason, Instrument... shares) {
        return new SmartList() {
            @Override public String id() {
                return PREFIX + id;
            }

            @Override public String name() {
                return name;
            }

            @Override public String about() {
                return "Was gerade " + name + " ist.";
            }

            @Override public List<WatchlistEntry> entries() {
                return List.of(shares).stream().map(InventedWorld::share).toList();
            }

            @Override public String nothing() {
                return "Gerade ist nichts da.";
            }

            @Override public Order order() {
                return order;
            }

            @Override public int limit() {
                return limit;
            }

            @Override public java.util.Set<WatchHint.Symbol> reasons(WatchlistEntry entry) {
                return reason == null ? java.util.Set.of() : java.util.Set.of(reason);
            }

            @Override public Subscription follow(Runnable changed) {
                return () -> { };
            }
        };
    }
}
