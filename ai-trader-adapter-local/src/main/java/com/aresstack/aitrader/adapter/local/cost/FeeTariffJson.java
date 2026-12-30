package com.aresstack.aitrader.adapter.local.cost;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.OwnConditions;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Translate between the tariff document and validated {@link FeeRule} objects. Reading is strict:
 * an unknown enum value, a malformed number or date, a duplicate rule id or a rule the domain
 * rejects fails the whole document, so a half-read tariff never prices anything. A fact that is
 * absent stays absent; nothing is filled in with zero.
 */
final class FeeTariffJson {
    /** The document cannot be turned into a tariff; the message names the rule and the field. */
    static final class InvalidTariffException extends RuntimeException {
        InvalidTariffException(String message) {
            super(message);
        }
    }

    private FeeTariffJson() {
    }

    static FeeTariff read(JsonNode data) {
        if (data == null || !data.isObject()) throw new InvalidTariffException("Tarifdokument ohne Inhalt.");
        String version = text(data, "version");
        if (version.isEmpty()) throw new InvalidTariffException("Ihnen fehlt die Version.");
        ZoneId zone;
        try {
            zone = ZoneId.of(text(data, "zone").isEmpty() ? "Europe/Berlin" : text(data, "zone"));
        } catch (RuntimeException invalid) {
            throw new InvalidTariffException("Unbekannte Zeitzone: " + text(data, "zone"));
        }
        JsonNode rules = data.get("rules");
        if (rules == null || !rules.isArray()) throw new InvalidTariffException("Ihnen fehlt die Liste rules.");
        List<FeeRule> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode node : rules) {
            FeeRule rule = rule(node);
            if (!ids.add(rule.id())) throw new InvalidTariffException("Regel-ID doppelt: " + rule.id());
            result.add(rule);
        }
        return new FeeTariff(version, zone, result, text(data, "source"), data.path("verified").asBoolean(false));
    }

    private static FeeRule rule(JsonNode node) {
        String id = text(node, "id");
        try {
            JsonNode schedule = node.get("feeSchedule");
            if (schedule == null || !schedule.isObject()) throw new InvalidTariffException("feeSchedule fehlt");
            FeeSchedule fees = new FeeSchedule(number(schedule, "fixed"), number(schedule, "percent"), number(schedule, "minimum"),
                    number(schedule, "maximum"));
            if (fees.fixed() == null && fees.percent() == null && fees.minimum() == null && fees.maximum() == null) {
                throw new InvalidTariffException("feeSchedule nennt keine Gebühr; eine kostenlose Regel braucht ausdrücklich fixed 0");
            }
            return new FeeRule(id, text(node, "broker"), text(node, "depotModel"), text(node, "venue"), text(node, "issuer"),
                    text(node, "productGroup"), constant(node, "side", OrderDraft.Side.class), constant(node, "orderType", OrderDraft.Type.class),
                    day(node, "validFrom"), day(node, "validTo"), text(node, "currency"), number(node, "minVolume"),
                    constant(node, "operator", VolumeOperator.class), constant(node, "basis", FeeRule.Basis.class), fees,
                    number(node, "thirdPartyCosts"), constant(node, "partialFills", FeeRule.PartialFillPolicy.class), text(node, "source"),
                    has(node, "checkedAt") ? Instant.parse(node.get("checkedAt").asText()) : null);
        } catch (RuntimeException invalid) {
            throw new InvalidTariffException("Regel " + id + ": " + invalid.getMessage());
        }
    }

    /** Amounts are written as text, so 3.90 comes back as 3.90. */
    static ObjectNode write(FeeTariff tariff) {
        ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("version", tariff.version());
        data.put("zone", tariff.zone().getId());
        data.put("source", tariff.source());
        data.put("verified", tariff.verified());
        ArrayNode rules = data.putArray("rules");
        for (FeeRule rule : tariff.rules()) {
            ObjectNode node = rules.addObject();
            node.put("id", rule.id());
            put(node, "broker", rule.broker());
            put(node, "depotModel", rule.depotModel());
            put(node, "venue", rule.venue());
            put(node, "issuer", rule.issuer());
            put(node, "productGroup", rule.productGroup());
            if (rule.side() != null) node.put("side", rule.side().name());
            if (rule.orderType() != null) node.put("orderType", rule.orderType().name());
            if (rule.validFrom() != null) node.put("validFrom", rule.validFrom().toString());
            if (rule.validTo() != null) node.put("validTo", rule.validTo().toString());
            node.put("currency", rule.currency());
            if (rule.minVolume() != null) node.put("minVolume", rule.minVolume().toPlainString());
            if (rule.operator() != null) node.put("operator", rule.operator().name());
            node.put("basis", rule.basis().name());
            ObjectNode schedule = node.putObject("feeSchedule");
            if (rule.feeSchedule().fixed() != null) schedule.put("fixed", rule.feeSchedule().fixed().toPlainString());
            if (rule.feeSchedule().percent() != null) schedule.put("percent", rule.feeSchedule().percent().toPlainString());
            if (rule.feeSchedule().minimum() != null) schedule.put("minimum", rule.feeSchedule().minimum().toPlainString());
            if (rule.feeSchedule().maximum() != null) schedule.put("maximum", rule.feeSchedule().maximum().toPlainString());
            if (rule.thirdPartyCosts() != null) node.put("thirdPartyCosts", rule.thirdPartyCosts().toPlainString());
            node.put("partialFills", rule.partialFills().name());
            put(node, "source", rule.source());
            if (rule.checkedAt() != null) node.put("checkedAt", rule.checkedAt().toString());
        }
        return data;
    }

    static OwnConditions conditions(JsonNode data) {
        return data == null ? OwnConditions.NONE : new OwnConditions(number(data, "discount"), number(data, "flat"), day(data, "flatUntil"));
    }

    static ObjectNode write(OwnConditions conditions) {
        ObjectNode data = JsonNodeFactory.instance.objectNode();
        if (conditions.discount() != null) data.put("discount", conditions.discount().toPlainString());
        if (conditions.flat() != null) data.put("flat", conditions.flat().toPlainString());
        if (conditions.flatUntil() != null) data.put("flatUntil", conditions.flatUntil().toString());
        return data;
    }

    private static void put(ObjectNode node, String field, String value) {
        if (!value.isEmpty()) node.put(field, value);
    }

    private static boolean has(JsonNode node, String field) {
        return node.hasNonNull(field) && !node.get(field).asText().isBlank();
    }

    private static String text(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.get(field).asText().strip() : "";
    }

    /** A decimal read from its literal text, so 3.90 stays 3.90 and never passes through a double. */
    private static BigDecimal number(JsonNode node, String field) {
        if (!has(node, field)) return null;
        JsonNode value = node.get(field);
        try {
            return value.isNumber() ? value.decimalValue() : new BigDecimal(value.asText().strip().replace(',', '.'));
        } catch (NumberFormatException invalid) {
            throw new InvalidTariffException(field + " ist keine Zahl: " + value.asText());
        }
    }

    private static LocalDate day(JsonNode node, String field) {
        if (!has(node, field)) return null;
        try {
            return LocalDate.parse(node.get(field).asText().strip());
        } catch (RuntimeException invalid) {
            throw new InvalidTariffException(field + " ist kein Datum (JJJJ-MM-TT): " + node.get(field).asText());
        }
    }

    private static <E extends Enum<E>> E constant(JsonNode node, String field, Class<E> type) {
        if (!has(node, field)) return null;
        try {
            return Enum.valueOf(type, node.get(field).asText().strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new InvalidTariffException(field + " hat den unbekannten Wert " + node.get(field).asText());
        }
    }
}
