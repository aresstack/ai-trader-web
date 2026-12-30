package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * What a window looks for: a single kind of product or several side by side, each with a sentence on what it is good
 * for. The windows for warrants and for certificates offer their own kinds, and both offer everything together.
 */
record Kinds(String id, String label, String purpose, String risk, List<ProductFamily> families) {
    private static final Kinds WARRANTS = several("warrants", "Alle Optionsscheine", "Klassische und Discount-Optionsscheine nebeneinander.", FinderKind.WARRANTS);
    private static final Kinds CERTIFICATES = several("certificates", "Alle Zertifikate", "Der passendste Vertreter jeder Art: Knock-out, Faktor, Discount, Bonus und mehr.", FinderKind.CERTIFICATES);
    private static final Kinds EVERYTHING = new Kinds("all", "Alle Arten im Vergleich", "Optionsscheine und Zertifikate nebeneinander, je Art der passendste Vertreter.", "",
            Arrays.stream(ProductFamily.values()).filter(family -> family.finder().isPresent()).toList());

    private static Kinds several(String id, String label, String purpose, FinderKind finder) {
        return new Kinds(id, label, purpose, "", of(finder));
    }

    private static Kinds single(ProductFamily family) {
        return new Kinds(family.name(), family == ProductFamily.WARRANT ? "Klassische Optionsscheine" : family.plural(), family.purpose(), family.risk(), List.of(family));
    }

    private static List<ProductFamily> of(FinderKind finder) {
        return Arrays.stream(ProductFamily.values()).filter(family -> family.finder().filter(finder::equals).isPresent()).toList();
    }

    /** Everything a window offers, its usual choice first. */
    static List<Kinds> offered(FinderKind window) {
        List<Kinds> offered = new ArrayList<>(List.of(window == FinderKind.WARRANTS ? WARRANTS : CERTIFICATES));
        of(window).forEach(family -> offered.add(single(family)));
        offered.add(EVERYTHING);
        return offered;
    }

    /** The choice remembered under this name, otherwise the usual one. */
    static Kinds named(FinderKind window, String id) {
        List<Kinds> offered = offered(window);
        return offered.stream().filter(kinds -> kinds.id().equals(id)).findFirst().orElse(offered.getFirst());
    }

    /** The choice that shows these families; empty when none are named. */
    static Optional<Kinds> covering(List<ProductFamily> families) {
        if (families.isEmpty()) return Optional.empty();
        if (families.size() == 1) return Optional.of(single(families.getFirst()));
        return Optional.of(WARRANTS.families().containsAll(families) ? WARRANTS : CERTIFICATES.families().containsAll(families) ? CERTIFICATES : EVERYTHING);
    }

    /** The kinds that can gain when this expectation comes true. */
    List<ProductFamily> possible(View view, boolean index) {
        return families.stream().filter(family -> family.refusal(view, index).isEmpty()).toList();
    }

    /** Why nothing of it can be found for this expectation; empty when something can. */
    Optional<String> refusal(View view, boolean index) {
        if (!possible(view, index).isEmpty()) return Optional.empty();
        return families.size() == 1 ? families.getFirst().refusal(view, index) : Optional.of("Für diese Erwartung gibt es davon nichts Passendes.");
    }
}
