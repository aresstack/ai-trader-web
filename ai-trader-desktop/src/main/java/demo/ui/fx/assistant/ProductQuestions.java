package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.assistant.Suggestions.Suggestion;

import java.util.List;
import java.util.Optional;

/**
 * What one asks about a warrant, knock-out or certificate, and what an advisor has to know to answer. The words follow
 * what it is and what is behind it: the share that falls under a call is the index that rises under a put.
 *
 * @param held whether it lies in the depot the user works with
 */
record ProductQuestions(ProductLink link, boolean held) {
    /** Empty for a share, an index, or nothing at all. */
    static Optional<ProductQuestions> about(ResearchServices services, Instrument instrument) {
        if (instrument == null) return Optional.empty();
        ProductLink link = services.findOr(ProductLinks.class, ProductLinks.none()).find(instrument);
        if (!link.product()) return Optional.empty();
        return Optional.of(new ProductQuestions(link, services.find(Holdings.class).flatMap(depot -> depot.of(instrument)).isPresent()));
    }

    /** What the user calls it: "Schein" or "Zertifikat". */
    String kind() {
        return ProductText.product(link).substring(4);
    }

    /** Its terms and the number the tools find it by, e.g. "Call auf Demo Chemie AG, Basispreis 45,00 €, läuft bis 20.03.2026, WKN DEMO06, im Depot". */
    String details() {
        Instrument product = link.instrument();
        String number = !product.wkn().isBlank() ? ", WKN " + product.wkn() : !product.isin().isBlank() ? ", ISIN " + product.isin() : "";
        return ProductText.describe(link) + number + (held ? ", im Depot" : "");
    }

    /** Short names, so that two of them fit into the narrow window at the side. */
    List<Suggestion> all() {
        boolean neuter = ProductText.product(link).startsWith("das ");
        String mine = (held ? neuter ? "mein " : "meinen " : neuter ? "dieses " : "diesen ") + kind();
        String share = link.known() ? ProductText.underlying(link.subject()) : "der Basiswert";
        String against = link.type().gainsWhenUnderlyingRises() ? " fällt" : " steigt";
        return List.of(
                new Suggestion(share.substring(4) + against + "?", "Was wird aus " + (held ? "meinem " : "diesem ") + kind() + ", wenn " + share + " 5 %" + against + "?"),
                held ? new Suggestion("Halten oder wechseln?", "Soll ich " + mine + " halten, verkaufen oder wechseln?")
                        : new Suggestion("Gibt es Besseres?", "Lohnt sich " + (neuter ? "dieses Zertifikat, oder gibt es ein besseres?" : "dieser Schein, oder gibt es einen besseren?")),
                new Suggestion(kind() + " erklären", "Erklär mir " + mine + ": Worauf setze ich damit, und was kann ich gewinnen und verlieren?"));
    }
}
