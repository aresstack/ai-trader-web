package demo.ui.fx;

import com.aresstack.aitrader.application.OrderFormRules;
import com.aresstack.aitrader.application.ReviewOrderDraft;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Render local order reviews and input errors in German. */
final class OrderReviewText {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private OrderReviewText() {
    }

    /** @param fee what the order costs as far as the program knows, in a line of its own; empty when it does not */
    static String describe(ReviewOrderDraft.Review review, String instrumentName,
                           Function<OrderDraft.Side, String> side, Function<OrderDraft.Type, String> type, String fee) {
        OrderDraft draft = review.draft();
        List<String> lines = new ArrayList<>();
        lines.add(review.rejected() ? "Unverbindlicher Entwurf – am Handelsplatz so nicht zulässig" : "Unverbindlicher Entwurf");
        lines.add(instrumentName + " · " + draft.listing().venue());
        describeOrder(review, side, type, "", lines);
        if (draft.validity() == null) lines.add("Gültigkeit: Standard des Brokers");
        else if (draft.validity() == OrderDraft.Validity.GOOD_TILL_DATE) lines.add("Gültig bis: " + DATE.format(draft.validUntil()));
        else lines.add("Gültigkeit: " + validityName(draft.validity()));
        if (draft.restriction() != OrderDraft.Restriction.NONE) lines.add("Ausführung: " + restrictionName(draft.restriction()));
        review.followUp().ifPresent(next -> {
            lines.add("Folgeorder (wird erst nach Ausführung aktiv):");
            describeOrder(next, side, type, "  ", lines);
        });
        for (OrderFormRules.Finding finding : review.findings()) {
            lines.add("Nicht zulässig: " + (finding.followUp() ? "Folgeorder – " : "") + violation(finding.violation()));
        }
        lines.add(fee.isBlank() ? "Kosten: unverbindliche Anbietervorschau über „Kosten“" : fee);
        return String.join("\n", lines);
    }

    private static void describeOrder(ReviewOrderDraft.Review review, Function<OrderDraft.Side, String> side,
                                      Function<OrderDraft.Type, String> type, String indent, List<String> lines) {
        OrderDraft draft = review.draft();
        lines.add(indent + side.apply(draft.side()) + " · Menge: " + plain(draft.quantity()) + " · " + type.apply(draft.type()));
        if (draft.limit() != null) lines.add(indent + "Limit: " + plain(draft.limit()));
        if (draft.stop() != null) lines.add(indent + "Stopp: " + plain(draft.stop()));
        if (draft.trailingOffset() != null) {
            TrailingOffset offset = draft.trailingOffset();
            lines.add(indent + "Trailing-Abstand: " + plain(offset.amount())
                    + (offset.unit() == TrailingOffset.Unit.PERCENT ? " %" : " " + draft.listing().currency()).stripTrailing());
        }
        String referenceLabel = draft.type() == OrderDraft.Type.TRAILING_STOP ? "Anfangs-Stopp ca.: " : "Referenzkurs: ";
        review.referencePrice().ifPresent(price -> lines.add(indent + referenceLabel + plain(price)));
        value(review).ifPresent(value -> lines.add(indent + "Kurswert ca.: " + value
                + (draft.type() == OrderDraft.Type.OCO ? " (am Stopp, " : " (") + "ohne Kosten und Steuern)"));
        for (ReviewOrderDraft.Hint hint : review.hints()) lines.add(indent + "Hinweis: " + hint(hint));
    }

    /** "1.250,00 USD, rund 1.000,00 EUR": the estimated value, and what it is in the currency of the account. */
    static Optional<String> value(ReviewOrderDraft.Review review) {
        return review.estimatedValue().map(value -> money(value) + " " + review.currency()
                + review.accountValue().map(own -> ", rund " + money(own.amount()) + " " + own.currency()).orElse(""));
    }

    static String typeName(OrderDraft.Type value) {
        if (value == null) return "";
        return switch (value) {
            case MARKET -> "Market (Bestens/Billigst)";
            case LIMIT -> "Limit";
            case STOP -> "Stop";
            case STOP_LIMIT -> "Stop-Limit";
            case TRAILING_STOP -> "Trailing-Stop";
            case OCO -> "OCO (Limit oder Stopp)";
        };
    }

    /** How the ticket names what follows a practice order: a purchase ends at a target or a stop. */
    static String exitName(OrderDraft.Type value, OrderDraft.Side side) {
        if (value == null || side != OrderDraft.Side.BUY) return typeName(value);
        return switch (value) {
            case OCO -> "Ziel oder Stopp";
            case LIMIT -> "Nur Ziel";
            case STOP -> "Nur Stopp";
            default -> typeName(value);
        };
    }

    static String validityName(OrderDraft.Validity value) {
        if (value == null) return "Standard des Brokers";
        return switch (value) {
            case GOOD_FOR_DAY -> "Tagesgültig";
            case GOOD_TILL_DATE -> "Bis Datum";
            case GOOD_TILL_CANCELLED -> "Bis auf Widerruf";
            case END_OF_MONTH -> "Bis Ultimo";
        };
    }

    static String restrictionName(OrderDraft.Restriction value) {
        if (value == null) return "";
        return switch (value) {
            case NONE -> "Ohne Zusatz";
            case IMMEDIATE_OR_CANCEL -> "Sofort oder Rest löschen (IOC)";
            case FILL_OR_KILL -> "Ganz oder gar nicht sofort (FOK)";
        };
    }

    static String unitName(TrailingOffset.Unit value) {
        if (value == null) return "";
        return value == TrailingOffset.Unit.PERCENT ? "%" : "absolut";
    }

    /** Where the offered forms come from; unknown capabilities are stated, not hidden. */
    static String capabilities(OrderFormRules.Options options) {
        String note = options.note().isBlank() ? "" : " " + options.note();
        if (options.source() == OrderCapabilities.Source.UNKNOWN) {
            return "Welche Ordertypen dieser Handelsplatz annimmt, ist nicht bekannt. Angeboten werden nur die üblichen." + note;
        }
        String origin = options.source() == OrderCapabilities.Source.SYNTHETIC ? "Demo-Ordermöglichkeiten" : "Ordermöglichkeiten des Handelsplatzes";
        if (options.types().isEmpty()) return origin + ": keine Orderaufgabe an diesem Handelsplatz." + note;
        return origin + "." + note;
    }

    static String violation(OrderFormRules.Violation violation) {
        return switch (violation) {
            case CAPABILITIES_UNKNOWN -> "Ob dieser Handelsplatz diese Orderform annimmt, ist nicht bekannt. Bitte eine übliche wählen.";
            case TYPE_NOT_SUPPORTED -> "Ordertyp wird an diesem Handelsplatz nicht angeboten.";
            case VALIDITY_NOT_SUPPORTED -> "Gültigkeit wird an diesem Handelsplatz nicht angeboten.";
            case RESTRICTION_NOT_SUPPORTED -> "Ausführungszusatz wird an diesem Handelsplatz nicht angeboten.";
            case TRAILING_UNIT_NOT_SUPPORTED -> "Trailing-Abstand in dieser Einheit nicht möglich.";
            case TRAILING_OFFSET_OUT_OF_RANGE -> "Trailing-Abstand außerhalb des zulässigen Bereichs.";
            case TRAILING_OFFSET_OFF_STEP -> "Trailing-Abstand passt nicht zur zulässigen Abstufung.";
            case BELOW_MINIMUM_QUANTITY -> "Menge unter der Mindestmenge.";
            case QUANTITY_OFF_STEP -> "Menge passt nicht zur Stückelung.";
            case LIMIT_OFF_TICK -> "Limit passt nicht zur Preisabstufung.";
            case STOP_OFF_TICK -> "Stopp passt nicht zur Preisabstufung.";
            case FOLLOW_UP_NOT_SUPPORTED -> "Folgeorders werden an diesem Handelsplatz nicht angeboten.";
            case FOLLOW_UP_OTHER_VENUE -> "Folgeorder muss am selben Handelsplatz liegen.";
        };
    }

    static String hint(ReviewOrderDraft.Hint hint) {
        return switch (hint) {
            case NO_REFERENCE_PRICE -> "Kein aktueller Kurs für eine Kurswertschätzung.";
            case PRICE_FACTOR_UNKNOWN -> "Preisfaktor unbekannt; Kurswert wird nicht geschätzt.";
            case LIMIT_CROSSES_MARKET -> "Limit liegt auf oder jenseits des aktuellen Kurses; sofortige Ausführung wahrscheinlich.";
            case STOP_TRIGGERS_IMMEDIATELY -> "Stopp liegt bereits auf oder jenseits des letzten Kurses.";
            case EXCEEDS_AVAILABLE_CASH -> "Kurswert übersteigt das verfügbare Guthaben.";
            case NO_CASH_IN_LISTING_CURRENCY -> "Kein Guthaben in der Handelswährung, und zum Umrechnen fehlt ein Wechselkurs.";
            case VALID_UNTIL_IN_PAST -> "Gültigkeitsdatum liegt in der Vergangenheit.";
        };
    }

    static String inputError(IllegalArgumentException failure) {
        String message = failure.getMessage() == null ? "" : failure.getMessage();
        return switch (message) {
            case "quantity must be positive." -> "Menge muss größer als null sein.";
            case "Limit price is required." -> "Limit angeben.";
            case "Stop price is required." -> "Stopp angeben.";
            case "Trailing offset is required." -> "Trailing-Abstand angeben.";
            case "Trailing offset must be positive." -> "Trailing-Abstand muss größer als null sein.";
            case "Trailing offset in percent must be below 100." -> "Trailing-Abstand in Prozent muss unter 100 liegen.";
            case "Valid-until date is required." -> "Gültigkeitsdatum angeben.";
            case "OCO sell limit must be above the stop." -> "OCO-Verkauf: Limit muss über dem Stopp liegen.";
            case "OCO buy limit must be below the stop." -> "OCO-Kauf: Limit muss unter dem Stopp liegen.";
            case "Execution restrictions only apply to market and limit orders." ->
                    "Ausführungszusätze gelten nur für Market- und Limit-Orders.";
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
