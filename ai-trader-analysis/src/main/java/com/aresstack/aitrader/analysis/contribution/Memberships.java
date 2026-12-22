package com.aresstack.aitrader.analysis.contribution;

import com.aresstack.aitrader.analysis.contribution.IndexMembershipPort.Membership;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Derives membership periods from the collected snapshots of an index. Only complete snapshots
 * count. The instant of a change is the collection time of the first snapshot that shows it,
 * which is when the change was noticed, not necessarily the provider's effective date.
 */
public final class Memberships {
    private Memberships() {
    }

    public static List<Membership> fromSnapshots(List<IndexComposition> snapshots) {
        List<IndexComposition> complete = snapshots.stream().filter(IndexComposition::complete)
                .sorted(Comparator.comparing(IndexComposition::collectedAt)).toList();
        if (complete.isEmpty()) {
            // Without a complete snapshot the newest one is all there is; no periods can be derived.
            return snapshots.stream().max(Comparator.comparing(IndexComposition::collectedAt))
                    .map(latest -> latest.members().stream()
                            .map(member -> new Membership(member.isin(), member.name(), "", null, null)).toList())
                    .orElse(List.of());
        }
        record Open(IndexMember member, Instant from) { }
        Map<String, Open> open = new LinkedHashMap<>();
        List<Membership> result = new ArrayList<>();
        for (int i = 0; i < complete.size(); i++) {
            IndexComposition snapshot = complete.get(i);
            Instant from = i == 0 ? null : snapshot.collectedAt();
            Map<String, IndexMember> present = new LinkedHashMap<>();
            for (IndexMember member : snapshot.members()) present.put(member.isin().toUpperCase(java.util.Locale.ROOT), member);
            for (var iterator = open.entrySet().iterator(); iterator.hasNext(); ) {
                var entry = iterator.next();
                if (!present.containsKey(entry.getKey())) {
                    result.add(new Membership(entry.getValue().member().isin(), entry.getValue().member().name(), "",
                            entry.getValue().from(), snapshot.collectedAt()));
                    iterator.remove();
                }
            }
            for (var entry : present.entrySet()) open.putIfAbsent(entry.getKey(), new Open(entry.getValue(), from));
        }
        List<Membership> current = new ArrayList<>();
        for (Open value : open.values()) current.add(new Membership(value.member().isin(), value.member().name(), "", value.from(), null));
        current.addAll(result);
        return current;
    }
}
