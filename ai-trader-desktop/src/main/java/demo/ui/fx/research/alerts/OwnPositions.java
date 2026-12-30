package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * How the user's own positions stand that hang on a security: the security itself and every product on it, in the depot
 * of the bank and in their practice accounts. In a few short lines for the card of an alarm.
 */
final class OwnPositions {
    /** A card is no depot. */
    private static final int MOST = 3;
    /** An older price does not belong to a price that has moved this moment. */
    private static final Duration CURRENT = Duration.ofMinutes(15);
    /** So long an issuer may take to follow the price of the share with that of the product. */
    private static final Duration FOLLOWS = Duration.ofSeconds(2);

    /**
     * One position.
     *
     * @param product empty for a position in the security itself
     * @param account which practice account it is in; empty for the bank
     * @param price   what one piece of a product brings; empty for the security itself, whose price is known
     * @param percent how much it has won or lost since the purchase; empty when nobody can tell
     */
    private record Mine(String product, String account, String price, Optional<Double> percent) {
        boolean itself() {
            return product.isEmpty();
        }

        /** "Dein Discount-Call 78,00 € (Übung): 2,17 €, +7,4 % seit dem Kauf". */
        String sentence() {
            String subject = itself() ? "Deine Position" : (product.startsWith("Aktienanleihe") ? "Deine " : "Dein ") + product;
            return subject + where() + ": " + figures() + percent.map(change -> " seit dem Kauf").orElse("");
        }

        /** "Discount-Call 78,00 € (Übung): 2,17 €, +7,4 %". */
        String row(String security) {
            return (itself() ? security : product) + where() + ": " + figures();
        }

        private String where() {
            return account.isEmpty() ? "" : " (" + account + ")";
        }

        private String figures() {
            return String.join(", ", Stream.of(price, percent.map(AlertText::signedPercent).orElse("")).filter(figure -> !figure.isEmpty()).toList());
        }
    }

    private final Holdings bank;
    private final Supplier<Optional<PracticeBroker>> practice;
    private final Supplier<ProductLinks> links;
    private final BiFunction<Instrument, Holding, Optional<ProductSituation>> situations;
    private final Clock clock;

    /** @param situations how a holding of a product stands; may block, empty when nobody can tell */
    OwnPositions(Holdings bank, Supplier<Optional<PracticeBroker>> practice, Supplier<ProductLinks> links,
                 BiFunction<Instrument, Holding, Optional<ProductSituation>> situations, Clock clock) {
        this.bank = bank;
        this.practice = practice;
        this.links = links;
        this.situations = situations;
        this.clock = clock;
    }

    /**
     * The lines, the bank's positions first; empty when there is none. Blocks while prices are read.
     *
     * @param since how far the price on the card is from what one piece of the security cost in euros, in percent, empty when
     *              nobody can tell; null when the card shows the price of another one, as for a barrier that comes near:
     *              then the security itself is a product like the others
     */
    List<String> on(Instrument security, Function<BigDecimal, Optional<Double>> since) {
        if ((since == null || products(InstrumentRef.of(security))) && !followed()) return List.of();
        List<Mine> all = new ArrayList<>(atTheBank(security, since));
        all.addAll(practised(security, since));
        if (all.isEmpty()) return List.of();
        if (all.size() == 1) return List.of(all.getFirst().sentence());
        List<String> lines = new ArrayList<>(List.of("Deine Positionen seit dem Kauf:"));
        // The line that only counts the rest takes the place of a position.
        int named = all.size() <= MOST ? all.size() : MOST - 1;
        for (Mine mine : all.subList(0, named)) lines.add(mine.row(security.name()));
        if (all.size() > named) lines.add("und " + (all.size() - named) + " weitere");
        return lines;
    }

    /** Whether the user holds a product on it. */
    private boolean products(InstrumentRef wanted) {
        ProductLinks known = links.get();
        return bank.all().stream().anyMatch(held -> hangsOn(known.find(held.security()), wanted))
                || practice().anyMatch(position -> hangsOn(known.find(position.instrument()), wanted));
    }

    private Stream<PracticePosition> practice() {
        return practice.get().stream().flatMap(broker -> broker.ownAccounts().stream().flatMap(account -> broker.positions(account).stream()));
    }

    /** The share has moved this moment; its products do so a moment later. */
    private static boolean followed() {
        try {
            Thread.sleep(FOLLOWS);
            return true;
        } catch (InterruptedException ended) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private List<Mine> atTheBank(Instrument security, Function<BigDecimal, Optional<Double>> since) {
        InstrumentRef wanted = InstrumentRef.of(security);
        List<Mine> found = new ArrayList<>();
        for (Holdings.Held held : bank.all()) {
            boolean itself = held.security().sameInstrument(wanted) || held.security().instrumentId().equalsIgnoreCase(security.id());
            if (itself && since != null) {
                held.holding().cost().flatMap(since).ifPresent(percent -> found.add(new Mine("", "", "", Optional.of(percent))));
                continue;
            }
            ProductLink link = links.get().find(held.security());
            if (!itself && !hangsOn(link, wanted)) continue;
            situations.apply(link.instrument(), held.holding()).ifPresent(now -> now.price().ifPresent(price -> found.add(
                    new Mine(ProductText.kind(link), "", ProductText.piece(price, now), now.profitShare().map(share -> share.doubleValue() * 100)))));
        }
        return itselfFirst(found);
    }

    private List<Mine> practised(Instrument security, Function<BigDecimal, Optional<Double>> since) {
        InstrumentRef wanted = InstrumentRef.of(security);
        List<Mine> found = new ArrayList<>();
        practice().forEach(position -> {
            String name = position.accountName().equals(PracticeAccount.USUAL_NAME) ? "Übung" : position.accountName();
            boolean itself = position.instrument().id().equals(security.id());
            if (itself && since != null) {
                // By the price on the card; the account may not have heard of it yet.
                Optional.ofNullable(position.averageCost()).flatMap(since).ifPresent(percent -> found.add(new Mine("", name, "", Optional.of(percent))));
                return;
            }
            ProductLink link = links.get().find(position.instrument());
            boolean current = position.bid() != null && position.bidTime() != null && position.bidTime().plus(CURRENT).isAfter(clock.instant());
            if (current && (itself || hangsOn(link, wanted))) found.add(new Mine(ProductText.kind(link), name, AlertText.price(position.bid(), position.listing().currency()),
                    Optional.ofNullable(position.resultPercent()).map(BigDecimal::doubleValue)));
        });
        return itselfFirst(found);
    }

    private static List<Mine> itselfFirst(List<Mine> found) {
        found.sort(Comparator.comparing(mine -> !mine.itself()));
        return found;
    }

    private static boolean hangsOn(ProductLink link, InstrumentRef wanted) {
        return link.product() && link.underlying().map(InstrumentRef::of).filter(wanted::sameInstrument).isPresent();
    }
}
