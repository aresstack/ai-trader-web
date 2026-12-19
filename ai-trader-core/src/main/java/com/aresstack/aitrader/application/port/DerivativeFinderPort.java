package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;

import java.util.List;

/**
 * A provider's derivative finders. The form is read from the provider so its filters are the
 * provider's, and a search is really executed there. Slow; call from a worker thread.
 */
public interface DerivativeFinderPort {
    /**
     * The provider's form for a finder and product type.
     *
     * @param productType the provider's product type value, empty for the finder's default
     */
    FinderForm form(FinderKind kind, String productType);

    FinderResultPage search(FinderQuery query);

    /**
     * Underlyings the provider offers for a name or identifier fragment; the option value is
     * what the form's underlying field expects.
     */
    List<FinderOption> underlyings(FinderKind kind, String text);
}
