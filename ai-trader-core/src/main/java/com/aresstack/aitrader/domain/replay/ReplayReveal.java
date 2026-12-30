package com.aresstack.aitrader.domain.replay;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What a case hid until it was over.
 *
 * @param days       the dates of the bars, in their order
 * @param price      the closing price of the day asked about in the currency of its exchange
 * @param market     what the other shares did meanwhile; null when that is not known
 * @param happenings what is known to have happened around the case, oldest first
 * @param answer     the right answer; null where there were none to choose from
 * @param warrant    the same trade made with a warrant; null when nothing was bought, or a warrant itself
 * @param offers     what became of the warrants to choose from; empty in all other exercises
 * @param verdict    in a few words whether the decision was right
 * @param remarks    the advisor's sentences on it
 */
public record ReplayReveal(ReplayResult result, String courseId, String name, String marketName, boolean invented,
                           List<LocalDate> days, double price, ReplayMarket market, List<ReplayHappening> happenings,
                           ReplayChoice answer, ReplayWarrant warrant, List<OfferCourse> offers, String verdict, List<String> remarks) {
    public ReplayReveal {
        Objects.requireNonNull(result, "result");
        days = List.copyOf(days);
        happenings = List.copyOf(happenings);
        remarks = List.copyOf(remarks);
        offers = List.copyOf(offers);
        verdict = verdict == null ? "" : verdict;
    }

    /** What became of one of the offered warrants. */
    public Optional<OfferCourse> offer(String id) {
        return offers.stream().filter(offer -> offer.id().equals(id)).findFirst();
    }
}
