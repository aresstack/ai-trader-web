package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.exchanges.VenueOffer.Standing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.product.ProductLink;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The comparison of the venues as one answer in plain words: where the order costs the least now, or brings the most, what
 * it comes to there, and what the user should know before acting. The window and the advisors say the same.
 *
 * @param lead   the beginning of a sentence that ends with the venue, e.g. "Am günstigsten bei"; without a venue the whole
 *               sentence, and empty while there is nothing to say yet
 * @param offer  the venue the answer is about; empty when none has a price to compare
 * @param amount what the order comes to there, e.g. "1.998,30 €"; empty without a venue
 * @param facts  what belongs to the amount, a few words each, the most important first
 * @param hint   whole sentences about what stands in the way or makes it dearer now; empty when nothing does
 */
public record VenueAnswer(String lead, Optional<VenueOffer> offer, String amount, List<String> facts, String hint) {
    public VenueAnswer {
        offer = offer == null ? Optional.empty() : offer;
        facts = List.copyOf(facts);
    }

    private static VenueAnswer sentence(String text) {
        return new VenueAnswer(text, Optional.empty(), "", List.of(), "");
    }

    /** All of it, as an advisor says it: "Am günstigsten bei Demo Xetra: 1.998,30 €. 19 Stück zu 104,92 € inklusive 4,90 € Gebühr; …" */
    public String told() {
        if (offer.isEmpty()) return lead;
        return lead + " " + offer.get().listing().venue() + (offer.get().direct() ? " (Direkthandel)" : "") + ": " + amount + ". " + String.join("; ", facts) + "."
                + (hint.isEmpty() ? "" : " " + hint);
    }

    /**
     * @param chosen the venue the other windows show the security at, or null; the best one is compared with it
     * @param link   the security and what moves it
     * @param home   the exchange on which its price is made; empty when it is not known
     */
    public static VenueAnswer of(VenueOffers.Answer answer, ListingId chosen, ProductLink link, Optional<HomeExchange> home, SpreadMemory memory,
                                 ZoneId zone) {
        if (answer.instrument().isIndex()) return sentence("Einen Index kann man nicht kaufen, nur Produkte darauf.");
        Optional<VenueOffer> best = answer.best();
        if (best.isEmpty()) return sentence(nobody(answer, link));
        boolean buy = answer.order().buy();
        VenueOffer offer = best.get();
        boolean over = offer.standing() == Standing.BEFORE;
        List<String> facts = new ArrayList<>();
        facts.add(pieces(answer, offer));
        compared(answer, offer, chosen, buy).ifPresent(facts::add);
        if (link.product()) VenueText.spread(offer.quote()).ifPresent(spread -> facts.add("Spanne " + spread));
        if (over) offer.priceTime().ifPresent(time -> facts.add("Kurs von " + QuoteText.moment(time, answer.at(), zone)));
        else offer.session().changes().filter(ends -> !offer.session().closed())
                .ifPresent(ends -> facts.add("geöffnet " + QuoteText.session(offer.session(), answer.at(), zone)));
        String lead = over ? buy ? "Zuletzt am günstigsten bei" : "Am meisten brachte zuletzt" : buy ? "Am günstigsten bei" : "Am meisten bringt";
        return new VenueAnswer(lead, best, VenueText.amount(offer).orElse(""), facts, hint(answer, offer, link, home, memory, zone));
    }

    /** "520 Stück zu 3,84 € inklusive 4,90 € Gebühr" */
    private static String pieces(VenueOffers.Answer answer, VenueOffer offer) {
        boolean buy = answer.order().buy();
        String pieces = VenueText.pieces(answer.order().quantity());
        String price = offer.price().map(found -> " zu " + VenueText.each(found.price(), offer.quote().currency())).orElse("");
        return pieces + price + VenueText.fee(offer, buy).map(fee -> (fee.startsWith("gebührenfrei") ? ", " : " ") + fee).orElse(", Gebühr noch offen");
    }

    /** Against the venue the user is at when that is another one, else against the next best. */
    private static Optional<String> compared(VenueOffers.Answer answer, VenueOffer best, ListingId chosen, boolean buy) {
        Optional<VenueOffer> here = chosen == null ? Optional.empty() : answer.row(chosen).filter(row -> row.rank() > 1 && row.behind().isPresent());
        Optional<VenueOffer> next = answer.rows().stream().filter(row -> row != best && row.behind().isPresent()).findFirst();
        return here.or(() -> next).flatMap(other -> VenueText.better(other, buy));
    }

    private static String hint(VenueOffers.Answer answer, VenueOffer offer, ProductLink link, Optional<HomeExchange> home, SpreadMemory memory, ZoneId zone) {
        Instant now = answer.at();
        return switch (offer.standing()) {
            case BEFORE -> opening(answer, zone);
            case DELAYED -> "Der Kurs kommt verzögert an, gerade kann er ein anderer sein.";
            case PARTLY -> offer.pieces().map(size -> "Zu diesem Kurs liegen dort nur " + VenueText.pieces(size) + ", der Rest kann "
                    + (answer.order().buy() ? "teurer werden." : "weniger bringen.")).orElse("");
            default -> Stream.concat(home.flatMap(found -> VenueText.withoutHome(found, offer, memory, now, zone)).stream(),
                    issuerSilent(answer, link, zone).stream()).collect(Collectors.joining(" "));
        };
    }

    /** Nobody trades now: who is the first to do so again? */
    private static String opening(VenueOffers.Answer answer, ZoneId zone) {
        // A venue whose hours are not known and that has fallen silent counts as closed; one that should be trading does not.
        if (answer.rows().stream().anyMatch(row -> row.session().state() == VenueSession.State.OPEN)) return "Gerade kommen keine neuen Kurse.";
        return "Gerade hat kein Handelsplatz geöffnet." + answer.rows().stream().filter(row -> row.session().closed() && row.session().changes().isPresent())
                .min(Comparator.comparing(row -> row.session().changes().get()))
                .flatMap(row -> VenueText.opens(row.session(), answer.at(), zone).map(when -> " " + row.listing().venue() + " öffnet " + when + ".")).orElse("");
    }

    /** That the house behind a product does not quote it now, although others do. */
    private static Optional<String> issuerSilent(VenueOffers.Answer answer, ProductLink link, ZoneId zone) {
        List<VenueOffer> desks = answer.rows().stream().filter(VenueOffer::direct).toList();
        if (!link.product() || desks.isEmpty() || desks.stream().anyMatch(desk -> desk.standing().compareTo(Standing.BEFORE) < 0
                || desk.quote().freshness() == Freshness.WAITING)) return Optional.empty();
        return Optional.of(VenueText.opens(desks.getFirst().session(), answer.at(), zone).map(when -> "Der Emittent stellt erst " + when + " wieder Kurse.")
                .orElse("Der Emittent stellt gerade keine Kurse."));
    }

    /** Why there is nothing to compare. */
    private static String nobody(VenueOffers.Answer answer, ProductLink link) {
        List<VenueOffer> rows = answer.rows();
        if (rows.isEmpty()) return "";
        if (rows.stream().anyMatch(row -> row.price().isPresent())) return "Ohne Wechselkurs lassen sich die Handelsplätze nicht vergleichen.";
        if (rows.stream().anyMatch(row -> row.quote().freshness() == Freshness.WAITING)) return "Kurse werden geladen …";
        if (!answer.order().buy()) return "Gerade kauft das niemand an.";
        boolean back = rows.stream().anyMatch(row -> row.quote().bid().isPresent());
        return link.product() ? back ? "Gerade wird nur zurückgekauft: Verkaufen geht, Kaufen nicht." : "Der Emittent stellt gerade keine Kurse."
                : "Gerade bietet das niemand an.";
    }
}
