package demo.ui.fx.research.product;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of everything that ties a warrant, knock-out or certificate to its underlying: which security
 * moves it, its terms and how it stands. Provide the services with {@code setup.services().provide(…)}.
 */
public final class ProductFeature {
    private ProductFeature() {
    }

    public static void install(ResearchSetup setup) {
        // The feature is built here; see docs/architecture/neue-fenster.md.
    }
}
