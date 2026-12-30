package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertSpeech;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * An alarm for a whole list has an ordinary one for each security on it, its parts. They are watched, stored and told like
 * any other alarm; only the user does not see them until they have something to say. This finds out which of them have to
 * come and to go, and how the whole stands.
 */
final class ListMembers {
    /** One alarm watches no more than this: each security takes a price of its own that keeps coming in. */
    static final int MOST = 100;
    private static final Comparator<AlertView> NEAREST = Comparator.comparing(AlertView::beyond)
            .thenComparingDouble(part -> part.distance() == null ? Double.MAX_VALUE : part.distance().percent()).thenComparing(part -> part.alert().name());

    /**
     * What has to happen so that the parts fit the list.
     *
     * @param gone    parts that go
     * @param changed parts that go on with another note or another end
     * @param joined  securities that need a part, instead of one that is gone or for the first time
     */
    record Plan(List<Alert> gone, List<Alert> changed, List<AlertLists.Member> joined) {
    }

    private ListMembers() {
    }

    /** The alarm with the name its list has now; the user may have given it another one. */
    static Alert named(Alert whole, AlertLists.Listed list) {
        ListCondition condition = (ListCondition) whole.condition();
        return list == null || list.name().equals(condition.name()) ? whole : whole.with(new ListCondition(condition.list(), list.name(), condition.each()));
    }

    /**
     * @param list   the list as it is now, or null when it is there no more
     * @param parts  what the alarm has so far
     * @param behind says of a part whether there is time nobody has looked at yet
     */
    static Plan plan(Alert whole, AlertLists.Listed list, List<Alert> parts, Predicate<Alert> behind, Instant now) {
        if (!whole.armed(now)) {
            // What happened before its end is still told, however late that comes out.
            boolean ended = !whole.proposed() && whole.expired(now);
            return new Plan(parts.stream().filter(part -> !ended || !part.unseen() && !behind.test(part)).toList(), List.of(), List.of());
        }
        if (list == null) return new Plan(parts, List.of(), List.of());
        List<Alert> gone = new ArrayList<>(), changed = new ArrayList<>();
        List<AlertLists.Member> joined = new ArrayList<>();
        Map<String, Alert> there = new HashMap<>();
        for (Alert part : parts) {
            if (part.instrument() == null || !list.holds().test(part.instrument()) || there.putIfAbsent(part.instrument().id(), part) != null) gone.add(part);
        }
        Set<String> seen = new HashSet<>();
        for (AlertLists.Member member : list.members()) {
            // The same security may stand there on two venues.
            if (seen.size() == MOST && !seen.contains(member.instrument().id())) break;
            if (!seen.add(member.instrument().id())) continue;
            Alert part = there.get(member.instrument().id());
            if (part != null && goesOn(whole, part, member)) {
                Alert told = part.with(whole.note(), whole.repeating(), whole.until());
                if (!told.equals(part)) changed.add(told);
                continue;
            }
            if (part != null) gone.add(part);
            joined.add(member);
        }
        return new Plan(gone, changed, joined);
    }

    /** Whether it waits for what the whole waits for, since the whole was set or switched on last, and where the list says. */
    private static boolean goesOn(Alert whole, Alert part, AlertLists.Member member) {
        return part.condition().equals(((ListCondition) whole.condition()).each()) && !part.created().isBefore(whole.created())
                && (member.listing() == null || part.listing() != null && member.listing().id().equals(part.listing().id()));
    }

    /** The alarm of one security; it is told as that of the whole, so what the user has said there counts here. */
    static AlertRequest request(Alert whole, AlertLists.Member member) {
        return new AlertRequest(member.instrument(), member.listing(), ((ListCondition) whole.condition()).each(), whole.note(), whole.by(),
                whole.part(member.instrument()), whole.repeating(), whole.until());
    }

    /**
     * How the whole stands: as near as the nearest of its parts, and watched as long as one of them is.
     *
     * @param list null when it is there no more
     */
    static AlertView view(AlertView whole, AlertLists.Listed list, List<AlertView> parts) {
        if (whole.state() != AlertView.State.ARMED && whole.state() != AlertView.State.WAITING) return whole;
        List<AlertView> near = parts.stream().filter(part -> part.alert().on()).sorted(NEAREST).toList();
        Map<String, Long> reasons = near.stream().filter(part -> !part.waiting().isEmpty()).collect(Collectors.groupingBy(AlertView::waiting, Collectors.counting()));
        String reason = reasons.entrySet().stream().max(Map.Entry.<String, Long>comparingByValue().thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                .map(Map.Entry::getKey).orElse("");
        long silent = reasons.values().stream().mapToLong(Long::longValue).sum(), watched = near.size() - silent;
        String waiting = list == null ? "Liste gibt es nicht mehr" : parts.isEmpty() ? list.nothing()
                : near.isEmpty() ? "jeder hat sich gemeldet" : watched == 0 ? reason
                : silent > 0 ? silent + " von " + near.size() + ": " + reason
                : list.size() > MOST ? list.size() - MOST + " von " + list.size() + ": höchstens " + MOST + " je Alarm" : "";
        Distance nearest = near.stream().filter(part -> part.distance() != null).findFirst()
                .map(part -> new Distance(part.distance().percent(), AlertSpeech.name(part.alert().name()) + " " + part.distance().text())).orElse(null);
        return new AlertView(whole.alert(), watched > 0 ? AlertView.State.ARMED : AlertView.State.WAITING, waiting, null, null, nearest, false, null, near);
    }

    static boolean whole(Alert alert) {
        return alert.condition() instanceof ListCondition;
    }

    static String list(Alert whole) {
        return ((ListCondition) whole.condition()).list();
    }
}
