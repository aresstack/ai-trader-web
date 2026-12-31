package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.KnockOutCondition;
import com.aresstack.aitrader.domain.product.ProductSituation.Level;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Sets an alarm for every knock-out product the user holds, as far from its barrier as they want to be warned.
 * That happens once: an alarm the user deletes stays away, and one they change is theirs. When the product is sold,
 * its alarm goes too.
 */
public final class KnockOutAlarms {
    /** Shown where an alarm says who has set it. */
    static final String BY = "Depot";
    private static final String KEY = "knockout:";
    private static final String LIMIT = "percent";
    /** A product sold while the program was off has been missing this many days before its alarm goes. */
    private static final int MISSING_DAYS = 7;
    /** Watched again once the price has got this much further away than where the alarm went off. */
    private static final double RECOVERED = 1.2;

    private final Supplier<Optional<AlertDesk>> alerts;
    private final ProductMemory memory;
    /** Where every product was seen in this run, by its key. */
    private final Map<String, String> places = new HashMap<>();

    /** @param alerts asked every time, for the desk may come later than this */
    public KnockOutAlarms(Supplier<Optional<AlertDesk>> alerts, ProductMemory memory) {
        this.alerts = Objects.requireNonNull(alerts, "alerts");
        this.memory = Objects.requireNonNull(memory, "memory");
    }

    /**
     * @param products every running product the user holds
     * @param read     the places that were read; what was seen in one of them and is missing now has been sold
     */
    void look(List<OwnProduct> products, Set<String> read, LocalDate today) {
        AlertDesk desk = alerts.get().orElse(null);
        if (desk == null) return;
        double wanted = memory.current().reminders().barrier();
        String limit = BigDecimal.valueOf(wanted).stripTrailingZeros().toPlainString();
        Map<String, String> before = limits();
        Set<String> held = products.stream().map(OwnProduct::key).collect(Collectors.toSet());
        Set<String> obsolete = new HashSet<>();
        for (String key : before.keySet()) {
            boolean sold = !held.contains(key) && (places.containsKey(key) && read.contains(places.get(key)) || missing(key, today));
            if (wanted > 0 && !sold) continue;
            if (!changed(desk, key, before.get(key))) desk.remove(KEY + key);
            places.remove(key);
            obsolete.add(occasion(key, before.get(key)));
        }
        List<AlertRequest> added = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (OwnProduct one : products) {
            if (wanted == 0 || !one.link().type().hasBarrier() || one.situation().barrier().isEmpty()) continue;
            places.put(one.key(), one.place());
            current.add(occasion(one.key(), limit));
            String earlier = before.get(one.key());
            if (limit.equals(earlier)) {
                again(desk, one);
                continue;
            }
            if (earlier != null) obsolete.add(occasion(one.key(), earlier));
            if (!one.situation().knockedOut() && !changed(desk, one.key(), earlier)) added.add(request(desk, one, limit));
        }
        memory.change(state -> state.forgetting(obsolete::contains).telling(current, today));
        if (!added.isEmpty()) desk.addUnasked(added);
    }

    private static AlertRequest request(AlertDesk desk, OwnProduct one, String limit) {
        return AlertRequest.of(one.link().instrument(), null, desk.kinds().create(KnockOutCondition.KIND, Map.of(LIMIT, limit)))
                .by(BY).key(KEY + one.key()).note(one.depot().isEmpty() ? "" : "Liegt im Übungskonto.");
    }

    /** It has gone off, the user has seen that, and the price has got away from the barrier since. */
    private static void again(AlertDesk desk, OwnProduct one) {
        Alert alert = desk.find(KEY + one.key()).orElse(null);
        // One that is off without having gone off was switched off by the user.
        if (alert == null || alert.on() || alert.last() == null || alert.last().time().isBefore(alert.created()) || !alert.last().seen()) return;
        double way = one.situation().barrier().map(Level::move).map(move -> Math.abs(move.doubleValue()) * 100).orElse(0.0);
        double limit = percent(alert).map(BigDecimal::doubleValue).orElse(Double.MAX_VALUE);
        if (!one.situation().knockedOut() && way >= limit * RECOVERED) desk.arm(alert.id());
    }

    /** Whether the user has made the alarm their own. */
    private static boolean changed(AlertDesk desk, String key, String limit) {
        return limit != null && desk.find(KEY + key).map(alert -> percent(alert).filter(now -> now.compareTo(new BigDecimal(limit)) == 0).isEmpty()).orElse(false);
    }

    private static Optional<BigDecimal> percent(Alert alert) {
        return alert.condition() instanceof KnockOutCondition condition ? Optional.of(condition.percent()) : Optional.empty();
    }

    // ── What was set, kept as "knockout:<product>@<limit>" with the last day the product was held ──

    private static String occasion(String key, String limit) {
        return KEY + key + "@" + limit;
    }

    private Map<String, String> limits() {
        Map<String, String> limits = new LinkedHashMap<>();
        for (String occasion : memory.current().told().keySet()) {
            int at = occasion.lastIndexOf('@');
            if (occasion.startsWith(KEY) && at > 0) limits.put(occasion.substring(KEY.length(), at), occasion.substring(at + 1));
        }
        return limits;
    }

    private boolean missing(String key, LocalDate today) {
        return memory.current().told().entrySet().stream().filter(told -> told.getKey().startsWith(KEY + key + "@"))
                .allMatch(told -> told.getValue().isBefore(today.minusDays(MISSING_DAYS)));
    }
}
