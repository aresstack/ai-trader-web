package demo.ui.fx.header;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.FxPairLookup;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.context.RateQuote;
import demo.ui.fx.connection.ConnectionController;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * The figures left of the title bar clock: the key interest rate of the United States, that of the euro
 * area and what one euro costs in US dollars, each behind one flag. The unit after the number tells them
 * apart and stays when the number is missing. The rates come from the central banks' own
 * publications and are asked again now and then; the exchange rate is the broker's live quote and runs
 * while the session is connected. What a figure is stands in its tooltip only; the exchange rate's tooltip
 * also draws its course of the last 24 hours.
 */
public final class FxMarketFacts {
    private static final String US_TITLE = "Leitzins der USA";
    private static final String EURO_TITLE = "Leitzins des Euroraums";
    private static final String PAIR_TITLE = "Preis eines Euros in US-Dollar";
    /** The publishers keep an answer for an hour; asking more often costs them nothing. */
    private static final Duration ASK_AGAIN = Duration.minutes(5);

    private static final java.util.logging.Logger LOG = java.util.logging.Logger.getLogger(FxMarketFacts.class.getName());
    private static final AggregationPeriod COURSE_STEP = AggregationPeriod.FIFTEEN_MINUTES;

    private final Item usRate = new Item(MarketFacts.percent(0), FlagIcon.Flag.UNITED_STATES);
    private final Item euroRate = new Item(MarketFacts.percent(0), FlagIcon.Flag.EURO_AREA);
    private final Item pair = new Item(MarketFacts.dollars(BigDecimal.ZERO), FlagIcon.Flag.EURO_AREA);
    private final Supplier<MarketContext> rates;
    private final MarketOverview market;
    private final ConnectionController connection;
    private final Executor worker;
    private Subscription subscription;
    private long version;
    /** The pair's listing while its quote runs, and what the course under the mouse is drawn from. */
    private Listing pairListing;
    private List<Candle> pairCandles = List.of();
    private MarketDataSnapshot pairQuote;
    private final PairCourseView course = new PairCourseView();

    /**
     * @param rates      the publishers of interest rates; may answer null while none is installed
     * @param market     the broker's instruments and quotes
     * @param connection the broker session, whose state decides whether a live quote can run
     */
    public FxMarketFacts(Supplier<MarketContext> rates, MarketOverview market, ConnectionController connection, Executor worker) {
        this.rates = rates;
        this.market = market;
        this.connection = connection;
        this.worker = worker;
        usRate.show(MarketFacts.rate(US_TITLE, MarketFacts.US_RATE, null, provider -> ""));
        euroRate.show(MarketFacts.rate(EURO_TITLE, MarketFacts.EURO_RATE, null, provider -> ""));
        pair.show(MarketFacts.missingPair(PAIR_TITLE, "Kein Kurs: nicht mit dem Broker verbunden."));
        // The figures live as long as the title bar; timer and listener may stay for the session.
        Timeline again = new Timeline(new KeyFrame(ASK_AGAIN, event -> {
            askRates();
            askCourse(version);
        }));
        again.setCycleCount(Timeline.INDEFINITE);
        again.play();
        askRates();
        if (connection != null) {
            connection.stateProperty().addListener((observable, before, now) -> follow(now));
            follow(connection.state());
        }
    }

    /** The figures from left to right; the one next to the clock comes last. */
    public List<Node> items() {
        return List.of(usRate, euroRate, pair);
    }

    /**
     * Shows as many figures as fit into {@code room}, each whole or not at all. The one next to the clock
     * stays longest, the outermost leaves first.
     *
     * @param gap the spacing the bar puts beside each figure
     */
    public void fit(double room, double gap) {
        List<Node> items = items();
        boolean fits = true;
        for (int k = items.size() - 1; k >= 0; k--) {
            Node item = items.get(k);
            room -= item.prefWidth(-1) + gap;
            fits = fits && room >= -0.5;
            if (item.isManaged() != fits) {
                item.setManaged(fits);
                item.setVisible(fits);
            }
        }
    }

    private void askRates() {
        worker.execute(() -> {
            MarketContext context = rates.get();
            List<MarketContext.Answer<RateQuote>> answers = context == null ? null : context.rates(1);
            MarketFacts.Fact us = MarketFacts.rate(US_TITLE, MarketFacts.US_RATE, answers, provider -> context.notice(provider));
            MarketFacts.Fact euro = MarketFacts.rate(EURO_TITLE, MarketFacts.EURO_RATE, answers, provider -> context.notice(provider));
            Platform.runLater(() -> {
                usRate.show(us);
                euroRate.show(euro);
            });
        });
    }

    void follow(ConnectionController.State state) {
        long request = ++version;
        Subscription old = subscription;
        subscription = null;
        pairListing = null;
        if (old != null) worker.execute(() -> close(old));
        // A quote that stopped running keeps its last value; its tooltip still says when it was received.
        if (state != ConnectionController.State.CONNECTED) {
            if (pairQuote == null) pair.show(MarketFacts.missingPair(PAIR_TITLE, "Kein Kurs: nicht mit dem Broker verbunden."));
            return;
        }
        if (pairQuote == null) pair.show(MarketFacts.missingPair(PAIR_TITLE, "Der Kurs wird beim Broker gesucht …"));
        worker.execute(() -> {
            try {
                FxPairLookup.Result looked = FxPairLookup.look(market::search, market::listings, "EUR", "USD");
                // What the search answered goes to the log either way: a missing rate is then explained by one look there.
                LOG.info("EUR/USD: " + String.join(" | ", looked.report()));
                if (looked.listings().isEmpty()) {
                    String searched = looked.report().isEmpty() ? "" : "\n" + String.join("\n", looked.report().stream().map(FxMarketFacts::brief).toList());
                    missing(request, "Die Suche des Brokers nennt kein Instrument für EUR/USD." + searched);
                    return;
                }
                Listing found = quoted(looked.listings());
                LOG.info("EUR/USD: Kurs von " + found.venue() + " (" + found.id().value() + "), " + looked.listings().size() + " Handelsplätze");
                Platform.runLater(() -> {
                    if (version == request && pairQuote == null) {
                        pair.show(MarketFacts.missingPair(PAIR_TITLE, "Abonniert bei " + found.venue() + ", bisher ist kein Kurs gekommen."));
                    }
                });
                Subscription created = market.subscribeMarketData(found,
                        snapshot -> Platform.runLater(() -> {
                            if (version != request) return;
                            pairQuote = snapshot;
                            pair.show(MarketFacts.pair(PAIR_TITLE, snapshot));
                            showCourse();
                        }),
                        error -> {
                            LOG.log(java.util.logging.Level.WARNING, "EUR/USD: Kursabo bei " + found.venue() + " meldet einen Fehler", error);
                            Platform.runLater(() -> {
                                if (version == request && pairQuote == null && (connection == null || !connection.isLinkDown())) {
                                    pair.show(MarketFacts.missingPair(PAIR_TITLE, "Der Broker liefert für " + found.venue() + " keinen Kurs: " + reason(error)));
                                }
                            });
                        });
                Platform.runLater(() -> {
                    if (version == request) {
                        subscription = created;
                        pairListing = found;
                        askCourse(request);
                    } else {
                        worker.execute(() -> close(created));
                    }
                });
            } catch (RuntimeException failure) {
                LOG.log(java.util.logging.Level.WARNING, "EUR/USD: Kurs nicht abonniert", failure);
                missing(request, "Der Kurs konnte nicht abonniert werden: " + reason(failure));
            }
        });
    }

    private void missing(long request, String why) {
        Platform.runLater(() -> {
            if (version == request) pair.show(MarketFacts.missingPair(PAIR_TITLE, why));
        });
    }

    /** The first listing that has a price right now; the first one at all when none has or none can be asked. */
    private Listing quoted(List<Listing> listings) {
        for (Listing listing : listings.subList(0, Math.min(listings.size(), 6))) {
            try {
                if (MarketFacts.value(market.marketData(listing)).isPresent()) return listing;
            } catch (RuntimeException unavailable) {
                // The next venue may answer.
            }
        }
        return listings.get(0);
    }

    private static String reason(Throwable failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    /** A report line cut for the tooltip; the log holds it whole. */
    private static String brief(String line) {
        return line.length() <= 110 ? line : line.substring(0, 109) + "…";
    }

    /** Reads the pair's recent candles; four days back, so a weekend still reaches the last trading day. */
    private void askCourse(long request) {
        Listing listing = pairListing;
        if (listing == null || version != request) return;
        worker.execute(() -> {
            try {
                HistoryRequest range = HistoryRequest.from(Instant.now().minus(java.time.Duration.ofDays(4)), ZoneId.systemDefault(),
                        COURSE_STEP);
                List<Candle> candles = market.history(listing, range).candles();
                Platform.runLater(() -> {
                    if (version != request) return;
                    pairCandles = candles;
                    showCourse();
                });
            } catch (RuntimeException failure) {
                // Without history the exchange rate keeps its plain tooltip.
            }
        });
    }

    private void showCourse() {
        MarketDataSnapshot quote = pairQuote;
        Optional<BigDecimal> live = quote == null ? Optional.empty() : MarketFacts.value(quote);
        Optional<BigDecimal> close = quote == null ? Optional.empty() : quote.previousClose();
        PairHistory.Course drawn = PairHistory.of(pairCandles, COURSE_STEP.length(), live, quote == null ? null : MarketFacts.valueAt(quote),
                close, Instant.now());
        if (drawn.drawable()) {
            course.show(drawn);
            course.explain(pair.explanation());
        }
        pair.graphic(drawn.drawable() ? course : null);
    }

    /** The course under the mouse on the exchange rate; for tests. */
    PairCourseView course() {
        return course;
    }

    private static void close(Subscription subscription) {
        try {
            subscription.close();
        } catch (RuntimeException ignored) {
            // The session is gone already.
        }
    }

    /** One figure: its flags, the number and the explanation as tooltip. */
    static final class Item extends HBox {
        private final Label value = new Label();
        private final Tooltip tip = new Tooltip();
        private final String usual;
        private String explanation = "";

        /** @param usual a number of the usual length; the figure keeps room for it while its number is missing */
        Item(String usual, FlagIcon.Flag... flags) {
            super(3);
            this.usual = usual;
            setAlignment(Pos.CENTER_RIGHT);
            // Whole or not at all: a narrow bar never cuts a number.
            setMinWidth(USE_PREF_SIZE);
            getStyleClass().add("market-fact");
            for (FlagIcon.Flag flag : flags) getChildren().add(FlagIcon.of(flag));
            getChildren().add(value);
            Tooltip.install(this, tip);
        }

        /** With and without its number the figure is equally wide, so nothing beside it moves when the number arrives. */
        @Override protected double computePrefWidth(double height) {
            double missing = snapSizeX(width(usual)) - snapSizeX(width(value.getText()));
            return super.computePrefWidth(height) + Math.max(0, missing);
        }

        private double width(String text) {
            Text measured = new Text(text);
            measured.setFont(value.getFont());
            return measured.getLayoutBounds().getWidth();
        }

        void show(MarketFacts.Fact fact) {
            value.setText(fact.text());
            explanation = fact.tip();
            tip.setText(tip.getGraphic() == null ? explanation : "");
            // A figure without a value steps back, so the eye goes to the ones that are there.
            setOpacity(fact.text().startsWith(MarketFacts.NONE) ? 0.5 : 1);
        }

        /** A picture above the explanation, e.g. the course of the figure; null for none. */
        void graphic(Node picture) {
            if (tip.getGraphic() == picture) return;
            tip.setGraphic(picture);
            // A picture carries the explanation itself, set left under it; the tooltip's own text would stand centred.
            tip.setContentDisplay(picture == null ? javafx.scene.control.ContentDisplay.TEXT_ONLY : javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
            tip.setText(picture == null ? explanation : "");
        }

        boolean explaining() {
            return tip.isShowing();
        }

        boolean hasGraphic() {
            return tip.getGraphic() != null;
        }

        String text() {
            return value.getText();
        }

        String explanation() {
            return explanation;
        }
    }
}
