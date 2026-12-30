package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.volatility.VolatilityPicture;
import com.aresstack.aitrader.application.volatility.VolatilityText;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison.Level;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;

import java.util.ArrayList;
import java.util.Optional;

/**
 * What warrants cost after a fall. Their price contains the fluctuation people expect, and right after a fall they
 * expect much. Once the share calms down that part of the price is gone, even while the share recovers.
 *
 * @param headline "Optionsscheine sind gerade teuer.", in the same words as the window about volatility
 * @param reason   the figures behind it and what follows from them
 * @param quiet    what the warrant that was found is left with at the target; null where it is not known or hardly differs
 */
record Dearness(String headline, String reason, Quiet quiet) {
    private static final String LESS = "Knock-outs und Discount-Optionsscheine hängen davon weniger ab.";
    /** Issuers take a little more than the usual fluctuation on quiet days too: the middle of what the program calls a usual price. */
    private static final double USUAL_PRICE = 1.1;
    /** Fewer points are lost among everything else that moves a warrant. */
    private static final double LEAST = 3;

    /**
     * The target reached with a share that has calmed down.
     *
     * @param hoped    result at the target with the fluctuation expected now, in percent of the money put in
     * @param left     the same with a usual one
     * @param expected fluctuation expected now, as a fraction a year
     * @param usual    the one it is worked out with
     */
    record Quiet(double hoped, double left, double expected, double usual) {
    }

    /**
     * Empty where warrants cost what they usually do, and while the prices are still being read: the first few say little.
     *
     * @param found the search the best product comes from; null before there is one
     */
    static Optional<Dearness> of(VolatilityPicture picture, FittingProducts.Result found, DerivativeAnalysis valuation) {
        if (picture == null || picture.loadingActual() || picture.searching()) return Optional.empty();
        VolatilityComparison comparison = picture.comparison().orElse(null);
        if (comparison == null || comparison.level() == Level.USUAL) return Optional.empty();
        String headline = VolatilityText.headline(picture), reason = VolatilityText.reason(picture);
        return Optional.of(comparison.level() == Level.CHEAP ? new Dearness(headline, reason, null)
                : new Dearness(headline, reason + "\n\n" + LESS, quiet(comparison, found, valuation).orElse(null)));
    }

    private static Optional<Quiet> quiet(VolatilityComparison comparison, FittingProducts.Result found, DerivativeAnalysis valuation) {
        ProductAnswer answer = found == null ? null : found.best().map(FittingProduct::answer).orElse(null);
        MarketInputs market = found == null ? null : found.inputs();
        if (answer == null || market == null || found.expectation() == null || answer.invested().signum() <= 0) return Optional.empty();
        // A list states the price of the share its quotes belong to.
        MarketInputs inputs = new MarketInputs(market.underlyingPrice().map(price -> answer.underlyingPrice()), market.volatility(), market.interestRate(), market.fxRate(), market.at());
        ProductCurve curve = valuation.curve(answer.terms(), answer.bid(), answer.ask(), inputs, new ArrayList<>()).orElse(null);
        if (curve == null || curve.volatility().isEmpty()) return Optional.empty();
        double usual = comparison.span().usual() * USUAL_PRICE, target = answer.atTarget().underlying().doubleValue();
        int day = found.expectation().days();
        double lost = curve.sale(target, day, 0, false) - curve.sale(target, day, usual - comparison.implied(), false);
        double points = lost * answer.quantity().doubleValue() / answer.invested().amount().doubleValue() * 100, hoped = answer.atTarget().percent().doubleValue() * 100;
        return points >= LEAST ? Optional.of(new Quiet(hoped, hoped - points, comparison.implied(), usual)) : Optional.empty();
    }

    /** "Wird die Aktie ruhiger, sind es am Ziel statt +11,3 % nur noch −4,0 %."; empty without figures. */
    String meaning() {
        return quiet == null ? "" : "Wird die Aktie ruhiger, sind es am Ziel statt " + PullbackText.percent(quiet.hoped()) + " nur noch " + PullbackText.percent(quiet.left()) + ".";
    }

    /** What that was worked out with; empty without figures. */
    String basis() {
        return quiet == null ? "" : "Derselbe Kurs am selben Tag, aber der Schein wird mit " + VolatilityText.percent(quiet.usual()) + " statt mit " + VolatilityText.percent(quiet.expected())
                + " erwarteter Schwankung bezahlt. Nach einem Rückgang geht sie meist zurück, sobald sich der Kurs erholt.";
    }
}
