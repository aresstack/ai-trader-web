package com.aresstack.aitrader.domain.ideas;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The answer to "What could I buy or sell right now?" as of one moment.
 *
 * @param computedAt when it was put together; {@code null} before the first run
 * @param session    newest trading day the prices reach; {@code null} without any prices
 * @param buy        ideas to buy, best first, five at most; empty means that nothing suggests itself today
 * @param positions  one advice per position of the user, the urgent ones first
 * @param watch      securities that need one more step
 * @param refused    candidates that were left out, with their reason
 * @param looked     how many securities were looked at
 * @param candidates how many of them a source proposed to buy or to watch
 * @param notes      what was missing in this run, in plain words
 */
public record IdeaBoard(Instant computedAt, LocalDate session, List<IdeaEntry> buy, List<PositionAdvice> positions, List<WatchIdea> watch,
                        List<RefusedIdea> refused, int looked, int candidates, List<String> notes) {
    public IdeaBoard {
        buy = List.copyOf(buy);
        positions = List.copyOf(positions);
        watch = List.copyOf(watch);
        refused = List.copyOf(refused);
        notes = List.copyOf(notes);
    }

    /** Before the first run. */
    public static IdeaBoard empty() {
        return new IdeaBoard(null, null, List.of(), List.of(), List.of(), List.of(), 0, 0, List.of());
    }

    public boolean computed() {
        return computedAt != null;
    }

    public Optional<IdeaEntry> idea(String id) {
        return buy.stream().filter(entry -> entry.idea().id().equals(id)).findFirst();
    }
}
