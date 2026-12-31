package demo.ui.fx.practice;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.practice.PracticeReport;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.account.OrderText;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The practice account for the advisors: they read how it stands, and they fill in the order ticket.
 * Sending stays with the user; no tool here places, changes or cancels an order.
 */
final class PracticeTools {
    /** So many of the latest bookings are told. */
    private static final int BOOKINGS = 12;

    private final PracticeDesk desk;
    private final MarketOverview overview;
    private final ListingPreference venues;

    private PracticeTools(PracticeDesk desk, MarketOverview overview, ListingPreference venues) {
        this.desk = desk;
        this.overview = overview;
        this.venues = venues;
    }

    static void register(DeskToolbox toolbox, PracticeDesk desk, MarketOverview overview, ListingPreference venues) {
        PracticeTools tools = new PracticeTools(desk, overview, venues);
        toolbox.topic(ToolTopic.of("practice", "the practice account: play money at real prices; read how it stands, fill in an order ticket for the "
                        + "user to send", "",
                "übungskonto", "übungsdepot", "übungsgeld", "spielgeld", "demokonto", "musterdepot", "papierhandel", "ausprobieren", "ausprobier",
                "ohne risiko", "ohne echtes geld", "probehalber", "zur übung", "üben"));
        toolbox.register(DeskTool.of("practice_read",
                "The user's practice accounts: play money traded against real prices, never a real order. For each one its value, "
                        + "the result today and since the start after fees, the positions with entry, bid, result, stop and target, "
                        + "the open orders and the latest bookings. Read it before you talk about a practice trade, and never "
                        + "mix it up with the real depot.",
                arguments -> DeskToolResult.text(tools.read())));
        toolbox.register(new DeskTool("practice_order_prepare",
                "Fill in the order ticket for the practice account and open it, when the user wants to try out a trade. It "
                        + "sends nothing: the user checks the ticket and presses send. Say which stop and target you suggest and why. "
                        + "With pieces or amount left out the user enters the number.",
                List.of(parameter("instrument", "Name, WKN or ISIN of the security.", DeskTool.Kind.TEXT, true),
                        parameter("side", "kaufen or verkaufen; kaufen when left out.", DeskTool.Kind.TEXT, false),
                        parameter("pieces", "Number of pieces.", DeskTool.Kind.NUMBER, false),
                        parameter("amount", "Instead of pieces: euros to spend, the fee included.", DeskTool.Kind.NUMBER, false),
                        parameter("limit", "Limit price in the currency of the venue; without one the order takes the next price.",
                                DeskTool.Kind.NUMBER, false),
                        parameter("rises_to", "Buying only, instead of a limit: wait with the purchase until the price has risen to this, "
                                + "e.g. above a resistance.", DeskTool.Kind.NUMBER, false),
                        parameter("stop", "Buying: price at which the pieces are sold again to limit the loss, for a warrant its own price "
                                + "and not that of the share behind it. Selling: price below which they are sold.", DeskTool.Kind.NUMBER, false),
                        parameter("target", "Buying only: price at which the pieces are sold again with a profit.", DeskTool.Kind.NUMBER, false),
                        parameter("reason", "Where the idea comes from, a few German words the user sees at the order and the position, "
                                + "e.g. Rücksetzer im Aufwärtstrend.", DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(tools.prepare(arguments))));
    }

    private static DeskTool.Parameter parameter(String name, String description, DeskTool.Kind kind, boolean required) {
        return new DeskTool.Parameter(name, description, kind, required);
    }

    // ── Reading ─────────────────────────────────────────────────

    private String read() {
        PracticeBroker broker = desk.broker();
        AccountId next = desk.account();
        List<String> accounts = new ArrayList<>();
        for (AccountId account : broker.ownAccounts()) accounts.add(read(broker, account, account.equals(next)));
        return String.join("\n\n", accounts);
    }

    private static String read(PracticeBroker broker, AccountId account, boolean next) {
        PracticeReport report = broker.report(account);
        List<String> lines = new ArrayList<>();
        lines.add("Übungskonto „" + report.name() + "“ (Spielgeld, echte Kurse)" + (next ? ", neue Übungsorders gehen hierhin" : ""));
        lines.add(PracticeWords.standing(report) + "\nStartguthaben " + PracticeWords.euros(report.startCapital()) + ", offen "
                + PracticeWords.signed(report.openResult()) + ", realisiert " + PracticeWords.signed(report.realisedResult()) + ", Gebühren bisher "
                + PracticeWords.euros(report.fees()));
        List<PracticePosition> positions = broker.positions(account);
        lines.add(positions.isEmpty() ? "Keine Positionen." : "Positionen:");
        for (PracticePosition position : positions) lines.add("- " + position(position));
        List<PracticeOrder> open = broker.practiceOrders(account).stream().filter(PracticeOrder::open).toList();
        lines.add(open.isEmpty() ? "Keine offenen Orders." : "Offene Orders:");
        for (PracticeOrder order : open) lines.add("- " + order(broker, account, order));
        List<PracticeBooking> bookings = broker.bookings(account);
        List<PracticeBooking> latest = bookings.subList(Math.max(0, bookings.size() - BOOKINGS), bookings.size());
        lines.add("Letzte Buchungen, die neueste zuletzt:");
        for (PracticeBooking booking : latest) lines.add("- " + booking(broker, account, booking));
        return String.join("\n", lines);
    }

    private static String position(PracticePosition position) {
        String currency = position.listing().currency();
        return position.instrument().name() + " (" + key(position.instrument()) + ", " + position.listing().venue() + "): "
                + PracticeWords.pieces(position.quantity()) + ", Einstieg " + PracticeWords.price(position.entry(), currency)
                + ", mit Gebühren " + PracticeWords.euros(position.averageCost()) + " je Stück, Geldkurs " + PracticeWords.price(position.bid(), currency)
                + (position.bidTime() == null ? "" : " von " + OrderText.time(position.bidTime())) + ", Wert " + PracticeWords.euros(position.value())
                + ", Ergebnis " + PracticeWords.signed(position.result()) + " (" + PracticeWords.percent(position.resultPercent()) + ")"
                + ", Stopp " + PracticeWords.price(position.stop(), currency) + ", Ziel " + PracticeWords.price(position.target(), currency)
                + ", gekauft " + OrderText.time(position.since()) + (position.origin().isBlank() ? "" : ", Anlass: " + position.origin());
    }

    private static String order(PracticeBroker broker, AccountId account, PracticeOrder order) {
        PracticeOrder.Terms terms = order.terms();
        String name = broker.instrument(account, terms.listing().instrumentId()).map(found -> found.instrument().name()).orElse(terms.listing().instrumentId());
        return OrderText.side(terms.side()) + " " + PracticeWords.pieces(terms.quantity()) + " " + name + ", "
                + PracticeWords.conditions(terms.type(), terms.limit(), terms.stop(), terms.trailingOffset(), terms.listing().currency())
                + ", " + terms.listing().venue() + (order.state() == PracticeOrder.State.DORMANT ? ", wartet auf die Ausführung der Order davor" : "")
                + (order.waitingFor().isBlank() ? "" : ". " + order.waitingFor());
    }

    private static String booking(PracticeBroker broker, AccountId account, PracticeBooking booking) {
        String name = booking.instrumentId().isEmpty() ? "" : " " + broker.instrument(account, booking.instrumentId())
                .map(found -> found.instrument().name()).orElse(booking.instrumentId());
        return OrderText.time(booking.time()) + " " + booking.kind().label() + name
                + (booking.quantity().signum() == 0 ? "" : ", " + PracticeWords.pieces(booking.quantity()))
                + (booking.price() == null ? "" : " zu " + PracticeWords.price(booking.price(), booking.currency()))
                + ", " + PracticeWords.signed(booking.cash())
                + broker.resultOf(account, booking.id()).map(result -> ", Ergebnis " + PracticeWords.signed(result)).orElse("");
    }

    private static String key(Instrument instrument) {
        return !instrument.wkn().isBlank() ? "WKN " + instrument.wkn() : !instrument.isin().isBlank() ? instrument.isin() : instrument.id();
    }

    // ── Preparing ───────────────────────────────────────────────

    private String prepare(Map<String, Object> arguments) {
        String wanted = text(arguments, "instrument");
        if (wanted == null) throw new IllegalArgumentException("Welches Wertpapier?");
        boolean sale = sale(text(arguments, "side"));
        PracticeBroker broker = desk.broker();
        AccountId account = desk.account();
        Optional<PracticePosition> held = broker.positions(account).stream().filter(position -> names(position.instrument(), wanted)).findFirst();
        if (sale && held.isEmpty()) throw new IllegalArgumentException("„" + wanted + "“ liegt nicht im Übungskonto; verkaufen geht nur, was vorher gekauft wurde.");
        Instrument instrument = held.map(PracticePosition::instrument)
                .or(() -> SelectionDefaults.instrument(overview.findInstruments(wanted).instruments(), wanted))
                .orElseThrow(() -> new IllegalArgumentException("Zu „" + wanted + "“ finde ich kein Wertpapier."));
        if (instrument.isIndex()) throw new IllegalArgumentException("Einen Index kann man nicht kaufen, nur Produkte darauf.");
        List<Listing> offered = sale ? List.of() : overview.listings(instrument);
        Listing listing = sale ? held.get().listing() : venues.choose(instrument, offered)
                .orElseThrow(() -> new IllegalArgumentException("Für " + instrument.name() + " ist kein Handelsplatz bekannt."));
        BigDecimal limit = number(arguments, "limit");
        BigDecimal from = sale ? null : number(arguments, "rises_to");
        if (limit != null && from != null) throw new IllegalArgumentException("limit und rises_to schließen sich aus.");
        BigDecimal stop = number(arguments, "stop");
        BigDecimal target = sale ? null : number(arguments, "target");
        BigDecimal pieces = number(arguments, "pieces");
        BigDecimal amount = number(arguments, "amount");
        OrderDraft.Side side = sale ? OrderDraft.Side.SELL : OrderDraft.Side.BUY;
        // The stop of a purchase belongs to the sale after it; the one it waits for is the price it rises to.
        BigDecimal trigger = sale ? stop : from;
        OrderDraft.Type type = trigger == null ? limit == null ? OrderDraft.Type.MARKET : OrderDraft.Type.LIMIT
                : limit == null ? OrderDraft.Type.STOP : OrderDraft.Type.OCO;
        if (pieces == null && amount != null) {
            pieces = broker.affordable(account, OrderDraft.builder(listing, side, type, BigDecimal.ONE).limit(limit).stop(trigger).build(), amount)
                    .orElseThrow(() -> new IllegalArgumentException("Ohne Kurs lässt sich die Menge für diesen Betrag nicht berechnen."));
            if (pieces.signum() == 0) throw new IllegalArgumentException("Der Betrag reicht nicht für ein Stück.");
        }
        if (pieces == null && sale) pieces = held.get().quantity();
        OrderDraft draft = OrderDraft.builder(listing, side, type, pieces == null ? BigDecimal.ONE : pieces).limit(limit).stop(trigger).build();
        // An advisor can correct itself; the user would find a ticket that cannot be sent.
        String refusal = broker.check(account, draft, sale ? null : new PracticeExit(stop, target)).refusal();
        if (!refusal.isEmpty()) throw new IllegalArgumentException(refusal);
        String reason = text(arguments, "reason");
        desk.prepare(new PracticeTicket(instrument, listing, side, pieces, limit, stop, target, reason == null ? "" : "Berater: " + reason, from, null));
        String currency = listing.currency(), closed = broker.closed(listing);
        return "Die Ordermaske ist für das Übungskonto „" + broker.name(account) + "“ ausgefüllt: " + (sale ? "Verkauf" : "Kauf") + " "
                + (pieces == null ? "ohne Stückzahl" : PracticeWords.pieces(pieces)) + " " + instrument.name() + " an " + listing.venue()
                + (limit == null ? "" : ", Limit " + PracticeWords.price(limit, currency))
                + (from == null ? "" : ", sobald der Kurs auf " + PracticeWords.price(from, currency) + " gestiegen ist") + (stop == null ? "" : ", Stopp " + PracticeWords.price(stop, currency))
                + (target == null ? "" : ", Ziel " + PracticeWords.price(target, currency))
                + ". Gesendet ist noch nichts, das macht der Nutzer mit „Übungsorder senden“."
                + (closed.isEmpty() ? "" : " " + closed);
    }

    private static boolean sale(String side) {
        if (side == null) return false;
        String word = side.toLowerCase(Locale.ROOT);
        if (word.startsWith("verk") || word.startsWith("sell")) return true;
        if (word.startsWith("kauf") || word.startsWith("buy")) return false;
        throw new IllegalArgumentException("„" + side + "“ ist weder kaufen noch verkaufen.");
    }

    private static boolean names(Instrument instrument, String wanted) {
        return instrument.id().equalsIgnoreCase(wanted) || instrument.isin().equalsIgnoreCase(wanted) || instrument.wkn().equalsIgnoreCase(wanted)
                || instrument.name().equalsIgnoreCase(wanted);
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null || value.toString().isBlank() ? null : value.toString().strip();
    }

    private static BigDecimal number(Map<String, Object> arguments, String name) {
        String value = text(arguments, name);
        if (value == null) return null;
        try {
            BigDecimal number = arguments.get(name) instanceof Number ? new BigDecimal(value) : Numbers.read(value).orElseThrow();
            if (number.signum() <= 0) throw new IllegalArgumentException("„" + name + "“ muss über null liegen.");
            return number;
        } catch (NumberFormatException wrong) {
            throw new IllegalArgumentException("„" + value + "“ ist keine Zahl (" + name + ").");
        }
    }
}
