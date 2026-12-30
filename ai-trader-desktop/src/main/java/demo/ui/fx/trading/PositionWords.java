package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.trading.position.PositionNote;
import com.aresstack.aitrader.application.trading.position.PositionRange;
import com.aresstack.aitrader.application.trading.position.WatchedPosition;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** How the positions window writes what the watch knows. */
final class PositionWords {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter OTHER_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);

    private PositionWords() {
    }

    /** What the user thinks of when they think of the position: the company, also when a warrant on it is held. */
    static String name(WatchedPosition held) {
        ProductLink link = held.link();
        return link.product() && link.known() ? link.subject().name() : held.position().instrument().name();
    }

    /** The paper behind the name, e.g. "Call 110,00 $"; empty for a share. */
    static String paper(WatchedPosition held) {
        return held.link().product() ? ProductText.kind(held.link()) : "";
    }

    /**
     * The line below the name: "Übungskonto · Call 110,00 $ · 300 Stück · noch 23 Tage". A narrow window cuts off the end.
     *
     * @param account whether it has to say where the position lies
     */
    static String about(WatchedPosition held, LocalDate today, boolean account) {
        List<String> parts = new ArrayList<>();
        if (account) parts.add(place(held.position()));
        String paper = paper(held);
        if (!paper.isEmpty()) parts.add(paper);
        parts.add(pieces(held.position().quantity()));
        held.link().lastDay().map(day -> left(today, day)).ifPresent(parts::add);
        return String.join(" · ", parts);
    }

    static String place(OwnPosition position) {
        return position.practising() ? position.account().isEmpty() ? "Übungskonto" : position.account() : "Depot";
    }

    static String pieces(BigDecimal quantity) {
        return TradingText.quantity(quantity) + " Stück";
    }

    private static String left(LocalDate today, LocalDate day) {
        long days = ChronoUnit.DAYS.between(today, day);
        return days < 0 ? "abgelaufen" : days == 0 ? "läuft heute aus" : days == 1 ? "noch ein Tag" : "noch " + days + " Tage";
    }

    /** "+13,6 %"; empty while nobody knows. */
    static String percent(OwnPosition position) {
        return position.percent() == null ? "" : AlertText.signedPercent(position.percent());
    }

    /** "+109,00 €"; empty while nobody knows. */
    static String result(OwnPosition position) {
        return position.result() == null ? "" : TradingText.signed(new Money(position.result(), position.currency()));
    }

    static int direction(OwnPosition position) {
        return position.result() != null ? position.result().signum() : position.percent() == null ? 0 : (int) Math.signum(position.percent());
    }

    static String price(BigDecimal value, PositionRange range) {
        return value == null ? TradingText.MISSING : AlertText.price(value, range.currency());
    }

    /** Where a mark comes from, for a tooltip. */
    static String origin(PositionRange.Mark mark) {
        return switch (mark.origin()) {
            case PLAN -> "aus deinem Handelsplan";
            case ALARM -> "aus deinem Alarm";
            case ORDER -> "aus deiner Verkaufsorder";
        };
    }

    /** "300 Stück, gekauft am 2. März für 2,67 €, jetzt 3,03 €"; only what is known. */
    static String bought(OwnPosition position, LocalDate today, ZoneId zone) {
        StringBuilder text = new StringBuilder(pieces(position.quantity()));
        Optional<String> since = Optional.ofNullable(position.since()).map(at -> day(at, today, zone));
        if (since.isPresent() || position.cost() != null) text.append(", gekauft");
        since.ifPresent(day -> text.append(" am ").append(day));
        if (position.cost() != null) text.append(" für ").append(AlertText.price(piece(position.cost()), position.currency()));
        if (position.price() != null) {
            text.append(", jetzt ").append(AlertText.price(piece(position.price()), position.listing() == null ? position.currency() : position.listing().currency()));
        }
        return text.toString();
    }

    /** The cost of one piece has as many decimals as a division leaves behind. */
    private static BigDecimal piece(BigDecimal price) {
        return price.setScale(price.abs().compareTo(BigDecimal.ONE) < 0 ? 3 : 2, RoundingMode.HALF_UP);
    }

    /** Every position as one row, for a file or for paper. */
    static CsvTable table(List<WatchedPosition> all) {
        List<List<String>> rows = new ArrayList<>();
        for (WatchedPosition held : all) {
            OwnPosition position = held.position();
            PositionRange range = held.range();
            rows.add(List.of(name(held), paper(held), position.instrument().wkn(), place(position), TradingText.quantity(position.quantity()),
                    position.value() == null ? "" : TradingText.number(position.value(), 2), position.result() == null ? "" : TradingText.number(position.result(), 2),
                    position.percent() == null ? "" : TradingText.number(BigDecimal.valueOf(position.percent()), 1), range.now() == null ? "" : price(range.now(), range),
                    range.stop() == null ? "" : price(range.stop().price(), range), range.target() == null ? "" : price(range.target().price(), range),
                    held.state().map(PositionNote::title).orElse(""), held.state().map(PositionNote::text).orElse("")));
        }
        return new CsvTable(List.of("Name", "Papier", "WKN", "Konto", "Stück", "Wert in Euro", "Ergebnis in Euro", "Ergebnis in %", "Kurs", "Stopp", "Ziel", "Lage", "Erklärung"), rows);
    }

    private static String day(Instant at, LocalDate today, ZoneId zone) {
        return day(LocalDate.ofInstant(at, zone), today);
    }

    static String day(LocalDate day, LocalDate today) {
        return (day.getYear() == today.getYear() ? DAY : OTHER_YEAR).format(day);
    }
}
