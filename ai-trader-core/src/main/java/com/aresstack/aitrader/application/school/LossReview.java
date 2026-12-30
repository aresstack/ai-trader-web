package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Why a practice trade lost money, as far as a few figures tell: the reason with the lesson about it, and one or two
 * sentences that put the finger on what happened. It never guesses: where the course of the share is not known, nothing
 * is said about it.
 */
public record LossReview(Reason reason, String text) {
    /** So little counts as standing still, as a fraction of the price. */
    private static final double STILL = 0.003;
    /** From so many days on it was mostly time that took the money, before that rather what the market expects. */
    private static final int LONG = 5;

    public enum Reason {
        /** The share touched the barrier. */
        KNOCKED_OUT("derivate/knock-out-auswaehlen"),
        /** The fees took more than the price did. */
        FEES("order/gebuehren-und-gewinnschwelle"),
        /** The share did what was hoped for or stood still, and a factor certificate lost on the way there. */
        FACTOR("derivate/faktorprodukte"),
        /** The same with a product in which neither time nor expectation counts for much. */
        SPREAD("derivate/spanne-und-emittent"),
        /** The same with a warrant that was held for days. */
        TIME_VALUE("derivate/zeitwert"),
        /** The same with a warrant within a few days. */
        EXPECTATION("derivate/erwartete-schwankung"),
        /** The price went the other way. */
        WRONG_WAY("risiko/wie-viel-darf-es-kosten");

        private final String lesson;

        Reason(String lesson) {
            this.lesson = lesson;
        }

        /** The id of the lesson about it. */
        public String lesson() {
            return lesson;
        }
    }

    /**
     * A trade that is over and lost money.
     *
     * @param result     what it brought in euros with all fees: negative
     * @param fees       the fees of buying and selling in euros
     * @param days       how many days it was held
     * @param product    what sort of product it was; null for a share
     * @param underlying what the product depends on, with its article: "die Aktie", "der Index"
     * @param knockedOut whether the product ended because a barrier was touched
     * @param move       how far the underlying went between buying and selling, as a fraction; null when it is not known
     */
    public record Trade(BigDecimal result, BigDecimal fees, long days, ProductType product, String underlying, boolean knockedOut, Double move) {
        public Trade {
            Objects.requireNonNull(result, "result");
            fees = Objects.requireNonNullElse(fees, BigDecimal.ZERO);
            underlying = underlying == null || underlying.isBlank() ? "der Basiswert" : underlying.strip();
            if (result.signum() >= 0) throw new IllegalArgumentException("Dieser Handel hat nichts verloren.");
        }

        /** With a share, which moves by itself. */
        public static Trade share(BigDecimal result, BigDecimal fees, long days) {
            return new Trade(result, fees, days, null, "", false, null);
        }
    }

    public LossReview {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(text, "text");
    }

    public static LossReview of(Trade trade) {
        String mover = Character.toUpperCase(trade.underlying().charAt(0)) + trade.underlying().substring(1);
        if (trade.knockedOut()) {
            return new LossReview(Reason.KNOCKED_OUT, mover
                    + " hat die Knock-out-Schwelle berührt. Damit war dein Schein sofort zu Ende, auch wenn der Kurs danach wieder dreht.");
        }
        BigDecimal loss = trade.result().negate();
        if (trade.fees().compareTo(loss) >= 0) {
            return new LossReview(Reason.FEES, "Der Kurs hat dir nichts genommen. Es waren die Gebühren für Kauf und Verkauf.");
        }
        if (trade.fees().add(trade.fees()).compareTo(loss) >= 0) {
            return new LossReview(Reason.FEES, "Das meiste davon haben die Gebühren für Kauf und Verkauf genommen, nicht der Kurs.");
        }
        // How a certificate stands against its share has many reasons; only for leveraged products there is one to name.
        if (trade.product() != null && trade.product().leveraged() && trade.move() != null) {
            boolean still = Math.abs(trade.move()) < STILL;
            if (still || trade.product().gainsWhenUnderlyingRises() == trade.move() > 0) return despite(trade, mover, still);
        }
        return new LossReview(Reason.WRONG_WAY, "Der Kurs lief gegen dich, das passiert jedem. Wie viel ein Fehler kosten darf, legst du vor dem Kauf fest.");
    }

    /** The share did nothing wrong, and yet the money is gone. */
    private static LossReview despite(Trade trade, String mover, boolean still) {
        String went = still ? mover + " steht fast da, wo du gekauft hast. "
                : mover + " ist um " + ProductText.percent(trade.move()) + (trade.move() > 0 ? " gestiegen" : " gefallen") + ", wie erhofft. ";
        return switch (trade.product()) {
            case FACTOR_LONG, FACTOR_SHORT -> new LossReview(Reason.FACTOR, went + "Dein Faktorpapier hat trotzdem verloren.");
            case TURBO_LONG, TURBO_SHORT -> new LossReview(Reason.SPREAD, went + "Dein Schein hat trotzdem verloren.");
            default -> trade.days() >= LONG ? new LossReview(Reason.TIME_VALUE, went + "Dein Schein hat in " + trade.days() + " Tagen trotzdem verloren.")
                    : new LossReview(still ? Reason.SPREAD : Reason.EXPECTATION, went + "Dein Schein hat trotzdem verloren.");
        };
    }
}
