package com.aresstack.aitrader.adapter.local.trader;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * Keeps what the user trades in one JSON file. A value this version does not know, or one that is missing,
 * falls back to the default of that value alone; the rest stays as the user set it.
 */
public final class JsonTraderProfileStore implements TraderProfiles.Store {
    private final VersionedJsonFile file;

    public JsonTraderProfileStore(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public Optional<TraderProfile> load() {
        return file.read().filter(JsonNode::isObject).map(JsonTraderProfileStore::profile);
    }

    @Override public void save(TraderProfile profile) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        names(data.putArray("markets"), profile.markets());
        data.put("horizon", profile.horizon().name());
        data.put("lossPerTrade", profile.lossPerTrade().amount().toPlainString());
        data.put("stakePerTrade", profile.stakePerTrade().amount().toPlainString());
        names(data.putArray("products"), profile.products());
        data.put("preferred", profile.preferred().name());
        data.put("risingOnly", profile.risingOnly());
        data.put("experience", profile.experience().name());
        file.write(data);
    }

    private static TraderProfile profile(JsonNode data) {
        TraderProfile standard = TraderProfile.standard();
        return new TraderProfile(
                several(data.path("markets"), TraderProfile.Market.class, standard.markets()),
                one(data.path("horizon"), TraderProfile.Horizon.class, standard.horizon()),
                amount(data.path("lossPerTrade"), standard.lossPerTrade()),
                amount(data.path("stakePerTrade"), standard.stakePerTrade()),
                several(data.path("products"), TraderProfile.Product.class, standard.products()),
                one(data.path("preferred"), TraderProfile.Product.class, standard.preferred()),
                data.path("risingOnly").asBoolean(standard.risingOnly()),
                one(data.path("experience"), TraderProfile.Experience.class, standard.experience()));
    }

    private static void names(ArrayNode target, Set<? extends Enum<?>> values) {
        values.forEach(value -> target.add(value.name()));
    }

    private static <E extends Enum<E>> E one(JsonNode node, Class<E> type, E otherwise) {
        for (E value : type.getEnumConstants()) if (value.name().equals(node.asText())) return value;
        return otherwise;
    }

    private static <E extends Enum<E>> Set<E> several(JsonNode nodes, Class<E> type, Set<E> otherwise) {
        EnumSet<E> found = EnumSet.noneOf(type);
        for (JsonNode node : nodes) {
            E value = one(node, type, null);
            if (value != null) found.add(value);
        }
        return found.isEmpty() ? otherwise : found;
    }

    private static Money amount(JsonNode node, Money otherwise) {
        try {
            BigDecimal value = new BigDecimal(node.asText());
            return value.signum() > 0 ? new Money(value, TraderProfile.CURRENCY) : otherwise;
        } catch (NumberFormatException damaged) {
            return otherwise;
        }
    }
}
