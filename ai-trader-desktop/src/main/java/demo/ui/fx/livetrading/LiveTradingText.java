package demo.ui.fx.livetrading;

import com.aresstack.aitrader.application.livetrading.AcceptancePreview;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.livetrading.QuoteState;
import com.aresstack.aitrader.domain.livetrading.TradeQuote;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** German texts for LiveTrading quote states; free of JavaFX so it can be unit tested. */
public final class LiveTradingText {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private LiveTradingText() {
    }

    public static String status(QuoteState state, Instant now, ZoneId zone) {
        return switch (state.status()) {
            case PENDING -> "Preisanfrage läuft …";
            case OFFERED -> state.tradeableAt(now) ? "Handelbar, noch " + remaining(state, now) + " s"
                    : "Quote abgelaufen.";
            case EXPIRED -> "Abgelaufen. Neue Preisanfrage möglich.";
            case REJECTED -> "Abgelehnt: " + state.message();
            case PRICE_CHANGED -> "Preis geändert. Neue Preisanfrage nötig.";
            case TIMED_OUT -> "Zeitüberschreitung: " + state.message();
            case FAILED -> "Fehler: " + state.message();
            case ACCEPTED -> state.message();
        };
    }

    /** Price, currency, quantity and confirmed validity of the last quote. */
    public static String quote(QuoteState state, ZoneId zone) {
        if (state.quote().isEmpty()) return "";
        TradeQuote quote = state.quote().get();
        String validity = quote.validUntil() == null ? "Gültigkeit nicht bestätigt"
                : "gültig bis " + TIME.withZone(zone).format(quote.validUntil());
        return side(state.request().side()) + " " + plain(quote.quantity()) + " Stk. zu " + plain(quote.price()) + " "
                + quote.currency() + " · " + quote.partner().name() + " · " + validity;
    }

    public static String preview(AcceptancePreview preview, String instrumentName, ZoneId zone) {
        OrderDraft draft = preview.draft();
        TradeQuote quote = preview.state().quote().orElseThrow();
        List<String> lines = new ArrayList<>();
        lines.add("Verbindliche Annahme (Vorschau)");
        lines.add(instrumentName + " · " + draft.listing().venue() + " · " + quote.partner().name());
        lines.add(side(draft.side()) + " · Menge: " + plain(quote.quantity()) + " · Preis: " + plain(quote.price())
                + " " + quote.currency());
        BigDecimal factor = draft.listing().priceFactor();
        if (factor != null) {
            lines.add("Kurswert: " + money(quote.quantity().multiply(quote.price()).multiply(factor)) + " "
                    + quote.currency() + " (ohne Kosten und Steuern)");
        }
        lines.add("Quote gültig bis: " + TIME.withZone(zone).format(quote.validUntil()));
        lines.add("Nach Bestätigung ist zusätzlich die Freigabe der Bank nötig.");
        return String.join("\n", lines);
    }

    static long remaining(QuoteState state, Instant now) {
        return state.quote().map(TradeQuote::validUntil)
                .map(until -> Math.max(0, (Duration.between(now, until).toMillis() + 999) / 1000)).orElse(0L);
    }

    private static String side(OrderDraft.Side side) {
        return side == OrderDraft.Side.BUY ? "Kauf" : "Verkauf";
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static String money(BigDecimal value) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }
}
