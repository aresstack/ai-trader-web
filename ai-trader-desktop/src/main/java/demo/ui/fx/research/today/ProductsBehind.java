package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.today.Kept;
import com.aresstack.aitrader.application.today.cards.FewAtATime;
import com.aresstack.aitrader.application.today.cards.Underlyings;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

/** What the program knows about warrants, knock-outs and certificates, as the start page asks for it: at once or not yet. */
final class ProductsBehind implements Underlyings {
    /** A sentence about days and percent does not change with every price. */
    private static final Duration LASTS = Duration.ofMinutes(1);

    private final ResearchServices services;
    private final Executor worker;
    private final LongSupplier nanos;
    private final Map<String, Kept<String>> sentences = new ConcurrentHashMap<>();

    ProductsBehind(ResearchServices services, Executor worker, LongSupplier nanos) {
        this.services = services;
        this.worker = new FewAtATime(worker, 2);
        this.nanos = nanos;
    }

    @Override public Optional<Behind> of(Instrument security) {
        ProductLink link = services.findOr(ProductLinks.class, ProductLinks.none()).find(security);
        if (!link.product()) return Optional.empty();
        return Optional.of(new Behind(link.underlying().orElse(null), link.listing().orElse(null), link.lastDay().orElse(null),
                link.type().hasBarrier() ? link.terms().map(terms -> terms.barrier()).orElse(null) : null));
    }

    @Override public Optional<String> situation(Instrument product) {
        return sentences.computeIfAbsent(product.id(), id -> new Kept<>(worker, nanos, LASTS, LASTS, () -> sentence(product))).get().filter(text -> !text.isEmpty());
    }

    private String sentence(Instrument product) {
        return services.find(ProductSituations.class).map(situations -> ProductText.sentence(situations.now(product))).orElse("");
    }
}
