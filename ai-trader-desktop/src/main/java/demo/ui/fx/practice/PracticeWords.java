package demo.ui.fx.practice;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeCheck;
import com.aresstack.aitrader.application.practice.PracticeEvent;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.practice.PracticeReport;
import com.aresstack.aitrader.application.trading.OrderOperation;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import demo.ui.fx.account.OrderText;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/** What the windows say about a practice account: short German sentences with all the figures a decision needs. */
public final class PracticeWords {
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter MONTH_AND_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);

    private PracticeWords() {
    }

    public static String euros(BigDecimal amount) {
        return amount == null ? "–" : new DecimalFormat("#,##0.00", GERMAN).format(amount.setScale(2, RoundingMode.HALF_UP)) + " €";
    }

    /** A result with its sign. */
    public static String signed(BigDecimal amount) {
        return amount == null ? "–" : withSign(amount) + " €";
    }

    public static String percent(BigDecimal value) {
        return value == null ? "–" : withSign(value) + " %";
    }

    /** Nothing won and nothing lost has no sign. */
    private static String withSign(BigDecimal value) {
        BigDecimal rounded = value.setScale(2, RoundingMode.HALF_UP);
        return new DecimalFormat(rounded.signum() == 0 ? "0.00" : "+#,##0.00;-#,##0.00", GERMAN).format(rounded);
    }

    public static String pieces(BigDecimal quantity) {
        return OrderText.quantity(quantity) + " Stück";
    }

    /** Money that is only an estimate, without cents; small amounts keep them. */
    private static String about(BigDecimal amount) {
        boolean small = amount.abs().compareTo(BigDecimal.TEN) < 0;
        return new DecimalFormat(small ? "#,##0.00" : "#,##0", GERMAN).format(amount.abs()) + " €";
    }

    /** What a product was chosen for, e.g. "Steigt Demo Bank AG bis 30. März auf 22,00 €". */
    static String expectation(String share, Expectation expectation, String currency, LocalDate today) {
        LocalDate day = today.plusDays(expectation.days());
        String when = (day.getYear() == today.getYear() ? MONTH : MONTH_AND_YEAR).format(day);
        return switch (expectation.view()) {
            case RISES -> "Steigt " + share + " bis " + when + " auf " + AlertText.price(expectation.target(), currency);
            case FALLS -> "Fällt " + share + " bis " + when + " auf " + AlertText.price(expectation.target(), currency);
            case SIDEWAYS -> "Bleibt " + share + " bis " + when + " um " + AlertText.price(expectation.target(), currency);
        };
    }

    /** What the purchase costs, brings and may lose, e.g. "Für 1.230 €: am Ziel etwa +410 €, am Stopp bei 18,50 € etwa −98 €". */
    static String outcome(ProductAnswer answer, String currency) {
        ProductAnswer.Outcome bad = answer.badCase();
        String worse = answer.atStop().isPresent() ? "am Stopp bei " + AlertText.price(bad.underlying(), currency)
                : "bei " + Expectation.BAD_CASE_PERCENT + " % in die falsche Richtung";
        return "Für " + about(answer.invested().amount()) + ": am Ziel etwa " + result(answer.atTarget()) + ", " + worse + " etwa " + result(bad);
    }

    private static String result(ProductAnswer.Outcome outcome) {
        BigDecimal amount = outcome.result().amount();
        return (amount.signum() < 0 ? "−" : "+") + about(amount);
    }

    static String price(BigDecimal value, String currency) {
        return OrderText.price(value) + (value == null || currency == null || currency.isBlank() ? "" : " " + (currency.equalsIgnoreCase("EUR") ? "€" : currency));
    }

    /** The price conditions of an order, e.g. "Limit 120,00 €" or "Stopp 110,00 €, dann Limit 109,50 €". */
    static String conditions(OrderDraft.Type type, BigDecimal limit, BigDecimal stop, TrailingOffset trailing, String currency) {
        return switch (type) {
            case MARKET -> "zum nächsten Kurs";
            case LIMIT -> "Limit " + price(limit, currency);
            case STOP -> "Stopp " + price(stop, currency);
            case STOP_LIMIT -> "Stopp " + price(stop, currency) + ", dann Limit " + price(limit, currency);
            case TRAILING_STOP -> "Trailing-Stop mit " + (trailing == null ? "–" : trailing.unit() == TrailingOffset.Unit.PERCENT
                    ? OrderText.quantity(trailing.amount()) + " %" : price(trailing.amount(), currency)) + " Abstand";
            case OCO -> "Limit " + price(limit, currency) + " oder Stopp " + price(stop, currency);
        };
    }

    private static String validity(OrderDraft draft) {
        if (draft.validity() == null) return "tagesgültig";
        return switch (draft.validity()) {
            case GOOD_FOR_DAY -> "tagesgültig";
            case GOOD_TILL_DATE -> "bis " + DAY.format(draft.validUntil());
            case GOOD_TILL_CANCELLED -> "bis auf Widerruf";
            case END_OF_MONTH -> "bis Monatsende";
        };
    }

    /** How an account stands in a few lines, e.g. for a tooltip. */
    public static String standing(PracticeReport report) {
        return "Gesamtwert " + euros(report.total()) + "\nHeute " + signed(report.todayResult()) + " (" + percent(report.todayPercent()) + ")"
                + "\nSeit Beginn " + signed(report.result()) + " (" + percent(report.resultPercent()) + ")"
                + "\nPositionen " + euros(report.positions()) + " zum Geldkurs, Guthaben " + euros(report.cash());
    }

    /** What open purchases hold back, as a line of its own for a tooltip; empty when nothing waits. */
    public static String reserved(PracticeReport report) {
        return report.reserved().signum() == 0 ? "" : "\nWeitere " + euros(report.reserved()) + " halten offene Kauforders fest.";
    }

    /** Everything the user should see once more before the order goes: what, at which price, and what it costs. */
    public static String overview(OrderDraft draft, PracticeExit exit, String instrumentName, PracticeCheck check) {
        String currency = draft.listing().currency();
        List<String> lines = new ArrayList<>();
        lines.add(OrderText.side(draft.side()) + " · " + pieces(draft.quantity()) + " · " + instrumentName);
        lines.add(conditions(draft.type(), draft.limit(), draft.stop(), draft.trailingOffset(), currency) + " · " + draft.listing().venue() + " · "
                + validity(draft));
        lines.add(costs(draft.side(), check));
        if (check != null && !check.replaced().isEmpty()) lines.add(replaced(check));
        if (exit != null && !exit.empty()) {
            List<String> parts = new ArrayList<>();
            if (exit.stop() != null) parts.add("Stopp " + price(exit.stop(), currency));
            if (exit.target() != null) parts.add("Ziel " + price(exit.target(), currency));
            lines.add("Danach verkaufen: " + String.join(" oder ", parts));
        }
        OrderDraft next = draft.followUp();
        if (next != null) {
            lines.add("Danach " + (next.side() == OrderDraft.Side.BUY ? "kaufen" : "verkaufen") + ": "
                    + conditions(next.type(), next.limit(), next.stop(), next.trailingOffset(), currency));
        }
        return String.join("\n", lines);
    }

    /** What the order moves on the account, e.g. "1.200,00 € + 12,90 € Gebühr = 1.212,90 €". */
    public static String costs(OrderDraft.Side side, PracticeCheck check) {
        if (check == null) return "";
        if (check.costs().isEmpty()) return check.missing();
        PracticeCheck.Costs costs = check.costs().get();
        String fee = euros(costs.fee()) + (costs.assumed() ? " Gebühr (angenommen)" : " Gebühr");
        return side == OrderDraft.Side.BUY
                ? euros(costs.value()) + " + " + fee + " = " + euros(costs.total())
                : euros(costs.value()) + " − " + fee + " = " + euros(costs.value().subtract(costs.fee()));
    }

    /** The last figure of {@link #costs} alone. */
    static String total(OrderDraft.Side side, PracticeCheck check) {
        return check.costs().map(costs -> euros(side == OrderDraft.Side.BUY ? costs.total() : costs.value().subtract(costs.fee()))).orElse("");
    }

    /** What a sale takes from the sales that are still waiting; empty when enough pieces are free. */
    static String replaced(PracticeCheck check) {
        return check.replaced().stream().map(change -> {
            PracticeOrder.Terms terms = change.order().terms();
            String waiting = conditions(terms.type(), terms.limit(), terms.stop(), terms.trailingOffset(), terms.listing().currency());
            return change.left().signum() == 0 ? "Ersetzt deinen offenen Verkauf: " + waiting + "."
                    : "Dein offener Verkauf (" + waiting + ") läuft mit " + pieces(change.left()) + " weiter.";
        }).collect(Collectors.joining("\n"));
    }

    /** What became of an order, a change or a cancellation the user has just sent. */
    public static String outcome(OrderSubmission result, PracticeBroker broker) {
        AccountId account = result.preview().account();
        String message = result.message().isBlank() ? "Nicht ausgeführt." : result.message();
        if (result.outcome() != OrderSubmission.Outcome.ACCEPTED) return message;
        if (result.preview().operation() == OrderOperation.CANCEL) return "Order gestrichen.";
        Optional<PracticeOrder> found = order(result, broker);
        if (found.isEmpty()) return "Order angenommen.";
        PracticeOrder order = found.get();
        return switch (order.state()) {
            case FILLED -> executed(broker, account, order);
            case WORKING, DORMANT -> (result.preview().operation() == OrderOperation.CHANGE ? "Order geändert." : "Order angenommen.")
                    + (order.waitingFor().isBlank() ? "" : " " + order.waitingFor());
            case CANCELLED, EXPIRED, EXPIRED_IMMEDIATE, REJECTED -> order.fills().isEmpty()
                    ? "Nicht ausgeführt." + (order.waitingFor().isBlank() ? "" : " " + order.waitingFor()) : executed(broker, account, order);
        };
    }

    /** The order the user has just sent, changed or cancelled, as it stands now. */
    static Optional<PracticeOrder> order(OrderSubmission result, PracticeBroker broker) {
        return result.order().flatMap(sent -> broker.practiceOrders(result.preview().account()).stream()
                .filter(order -> order.id().equals(sent.id())).findFirst());
    }

    /** An order that waits, e.g. "50 Stück kaufen, Limit 19,00 €.", and what holds it up besides the price. */
    static String waiting(PracticeOrder order) {
        PracticeOrder.Terms terms = order.terms();
        return pieces(terms.quantity()) + (terms.side() == OrderDraft.Side.BUY ? " kaufen, " : " verkaufen, ")
                + conditions(terms.type(), terms.limit(), terms.stop(), terms.trailingOffset(), terms.listing().currency()) + "."
                + (order.waitingFor().isBlank() ? "" : " " + order.waitingFor());
    }

    private static String executed(PracticeBroker broker, AccountId account, PracticeOrder order) {
        if (order.fills().isEmpty()) return "Order ausgeführt.";
        PracticeOrder.Fill fill = order.fills().getLast();
        String text = (order.terms().side() == OrderDraft.Side.BUY ? "Gekauft: " : "Verkauft: ") + pieces(fill.quantity()) + " zu "
                + price(fill.price(), order.terms().listing().currency());
        Optional<PracticeBooking> booking = broker.bookings(account).stream().filter(line -> line.id().equals(fill.bookingId())).findFirst();
        if (booking.isPresent()) text += ", Gebühr " + euros(booking.get().fee());
        BigDecimal missing = order.terms().quantity().subtract(fill.quantity());
        return text + broker.resultOf(account, fill.bookingId()).map(result -> ", Ergebnis " + signed(result)).orElse("") + "."
                + (missing.signum() > 0 ? " Mehr gab es zu diesem Preis nicht, der Rest ist verfallen (" + pieces(missing) + ")." : "");
    }

    /** What is special about a booking: that it was caught up from the candles, or that nobody confirmed its fee. */
    static String remark(PracticeBooking booking) {
        List<String> parts = new ArrayList<>();
        if (!booking.note().isBlank()) parts.add(booking.note());
        boolean trade = booking.kind() == PracticeBooking.Kind.BUY || booking.kind() == PracticeBooking.Kind.SELL;
        if (trade && booking.caughtUp()) parts.add("Nachgeholt, das Programm war aus.");
        if (trade && booking.feeAssumed()) parts.add("Gebühr angenommen.");
        return String.join(" ", parts);
    }

    /** Headline of something that happened while the user did something else. */
    static String headline(PracticeEvent event) {
        String name = event.instrument().name();
        return switch (event.kind()) {
            case EXECUTED -> "Übung: " + name + (event.order().filter(order -> order.terms().side() == OrderDraft.Side.SELL).isPresent()
                    ? " verkauft" : " gekauft");
            case EXPIRED -> "Übung: Order für " + name + " abgelaufen";
            case REFUSED -> "Übung: Order für " + name + " nicht ausgeführt";
            case DIVIDEND -> "Übung: Dividende von " + name;
            case PRODUCT_ENDED -> "Übung: " + name + " ist beendet";
        };
    }

    /** The figures belonging to {@link #headline}. */
    static String details(PracticeEvent event, PracticeBroker broker) {
        Optional<PracticeOrder> order = event.order();
        if (event.kind() == PracticeEvent.Kind.EXECUTED && order.isPresent()) return executed(broker, event.account(), order.get());
        if (event.booking().isPresent()) {
            PracticeBooking booking = event.booking().get();
            String amount = booking.cash().signum() == 0 ? "Keine Zahlung" : signed(booking.cash());
            String result = booking.kind() == PracticeBooking.Kind.DIVIDEND ? ""
                    : broker.resultOf(event.account(), booking.id()).map(value -> ", Ergebnis " + signed(value)).orElse("");
            return amount + result + "." + (booking.note().isBlank() ? "" : " " + booking.note());
        }
        return order.map(PracticeOrder::waitingFor).filter(reason -> !reason.isBlank()).orElse("Die Gültigkeit ist vorbei.");
    }
}
