package demo.ui.fx;

import com.aresstack.aitrader.application.ReviewOrderDraft;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Render local order reviews and input errors in German. */
final class OrderReviewText {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private OrderReviewText() {
    }

    static String describe(ReviewOrderDraft.Review review, String instrumentName,
                           Function<OrderDraft.Side, String> side, Function<OrderDraft.Type, String> type) {
        OrderDraft draft = review.draft();
        List<String> lines = new ArrayList<>();
        lines.add("Unverbindlicher Entwurf");
        lines.add(instrumentName + " · " + draft.listing().venue());
        lines.add(side.apply(draft.side()) + " · Menge: " + plain(draft.quantity()) + " · " + type.apply(draft.type()));
        if (draft.limit() != null) lines.add("Limit: " + plain(draft.limit()));
        if (draft.stop() != null) lines.add("Stop: " + plain(draft.stop()));
        lines.add("Gültig bis: " + (draft.validUntil() == null ? "nicht angegeben" : DATE.format(draft.validUntil())));
        review.referencePrice().ifPresent(price -> lines.add("Referenzkurs: " + plain(price)));
        review.estimatedValue().ifPresent(value ->
                lines.add("Kurswert ca.: " + money(value) + " " + review.currency() + " (ohne Kosten und Steuern)"));
        for (ReviewOrderDraft.Hint hint : review.hints()) lines.add("Hinweis: " + hint(hint));
        lines.add("Kosten: nicht enthalten – unverbindliche Anbietervorschau über „Kosten“.");
        return String.join("\n", lines);
    }

    static String hint(ReviewOrderDraft.Hint hint) {
        return switch (hint) {
            case NO_REFERENCE_PRICE -> "Kein aktueller Kurs für eine Kurswertschätzung.";
            case PRICE_FACTOR_UNKNOWN -> "Preisfaktor unbekannt; Kurswert wird nicht geschätzt.";
            case LIMIT_CROSSES_MARKET -> "Limit liegt auf oder jenseits des aktuellen Kurses; sofortige Ausführung wahrscheinlich.";
            case STOP_TRIGGERS_IMMEDIATELY -> "Stop liegt bereits auf oder jenseits des letzten Kurses.";
            case EXCEEDS_AVAILABLE_CASH -> "Kurswert übersteigt das verfügbare Guthaben.";
            case NO_CASH_IN_LISTING_CURRENCY -> "Kein Guthaben in der Handelswährung gemeldet; Fremdwährungen werden nicht umgerechnet.";
            case VALID_UNTIL_IN_PAST -> "Gültigkeitsdatum liegt in der Vergangenheit.";
        };
    }

    static String inputError(IllegalArgumentException failure) {
        String message = failure.getMessage() == null ? "" : failure.getMessage();
        return switch (message) {
            case "quantity must be positive." -> "Menge muss größer als null sein.";
            case "Limit price is required." -> "Limit angeben.";
            case "Stop price is required." -> "Stop angeben.";
            case "" -> "Eingabe unvollständig.";
            default -> message;
        };
    }

    private static String money(BigDecimal value) {
        return new java.text.DecimalFormat("#,##0.00",
                java.text.DecimalFormatSymbols.getInstance(java.util.Locale.GERMANY)).format(value);
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
