package demo.ui.fx.world;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.Source;
import com.aresstack.aitrader.application.world.WorldCountries;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The way back from a share to the world: the countries it earns in and buys from, with how much happens there. The
 * events that reach it stand beside it in the list.
 */
final class ShareView extends BorderPane {
    /**
     * One country of the share.
     *
     * @param percent null when the link is known but not its size
     * @param events  how many events are running there
     */
    record Place(String code, String country, Double percent, String what, String note, String url, int events) {
        @Override public String toString() {
            return country + ": " + what + (events == 0 ? "" : " · " + running(events)) + (note.isEmpty() ? "" : " · " + note);
        }
    }

    private final Label name = new Label();
    private final Label about = new Label();
    private final IconButton back = new IconButton(Icons.ARROW_LEFT, "Zurück");
    private final ListView<Place> places = new ListView<>();
    private final EmptyState empty = new EmptyState(Icons.GLOBE, "");
    private Company company;

    /**
     * @param onCountry a country was clicked
     * @param openChart opens the chart of the share
     * @param openMenu  opens the menu of everything the program can do with a share, at the given control
     * @param onBack    in a narrow window: the list again
     */
    ShareView(Consumer<String> onCountry, Consumer<Company> openChart, BiConsumer<Company, Node> openMenu, Runnable onBack) {
        getStyleClass().add("case-view");
        setMinSize(0, 0);
        name.getStyleClass().add("case-heading");
        name.setWrapText(true);
        about.getStyleClass().add("case-line");
        about.setWrapText(true);
        IconButton chart = new IconButton(Icons.CANDLES, "Chart öffnen");
        chart.setOnAction(event -> openChart.accept(company));
        IconButton more = new IconButton(Icons.MORE, "Alarm, Watchlist, Optionsscheine und mehr");
        more.setOnAction(event -> openMenu.accept(company, more));
        back.setOnAction(event -> onBack.run());
        demo.ui.fx.present.AdvisorMay.press(back);
        VBox titles = new VBox(1, name, about);
        titles.setMinWidth(0);
        HBox.setHgrow(titles, Priority.ALWAYS);
        HBox head = new HBox(4, back, titles, chart, more);
        head.setAlignment(Pos.TOP_LEFT);
        head.getStyleClass().add("case-head");
        places.setId("world-places");
        places.setAccessibleText("Umsatz- und Lieferländer");
        places.getStyleClass().add("world-places");
        places.setCellFactory(list -> new Cell());
        places.setPlaceholder(empty);
        places.setOnMouseClicked(event -> {
            Place chosen = places.getSelectionModel().getSelectedItem();
            if (event.getButton() == MouseButton.PRIMARY && chosen != null) onCountry.accept(chosen.code());
        });
        setTop(head);
        setCenter(places);
    }

    void showBack(boolean wanted, String where) {
        back.setVisible(wanted);
        back.setManaged(wanted);
        back.setTooltipText(where);
    }

    /**
     * @param where  "Depot", "Watchlist"; empty for a share the user does not own
     * @param events running events by country
     */
    void show(Company share, String where, List<Exposure> exposures, Map<String, Integer> events, Industries industries, WorldCountries countries) {
        company = share;
        name.setText(share.name());
        StringBuilder text = new StringBuilder(share.main().isEmpty() ? "" : industries.label(share.main()));
        if (!share.home().isEmpty()) text.append(text.isEmpty() ? "" : " · ").append("Sitz: ").append(countries.brief(share.home()));
        if (!where.isEmpty()) text.append(" · ").append(where);
        about.setText(text.toString());
        List<Place> next = places(exposures, events, countries);
        if (!next.equals(places.getItems())) places.getItems().setAll(next);
        empty.show(Icons.GLOBE, "Umsatzländer von " + share.name() + " sind noch nicht hinterlegt.")
                .reason("Die Zahlen stammen aus Geschäftsberichten. Der Berater für Unternehmen kann sie nachlesen und eintragen.");
    }

    List<Place> places() {
        return List.copyOf(places.getItems());
    }

    /** The countries of a share in words, the largest first. */
    static List<Place> places(List<Exposure> exposures, Map<String, Integer> events, WorldCountries countries) {
        return exposures.stream().map(exposure -> place(exposure, events, countries)).toList();
    }

    private static Place place(Exposure exposure, Map<String, Integer> events, WorldCountries countries) {
        String what = exposure.percent() == null ? exposure.supply() ? "kauft dort ein" : "verkauft dort"
                : BriefingText.percent(exposure.percent()) + " " + exposure.whole();
        Source source = exposure.source();
        String note = exposure.period() + (source == null ? "" : (exposure.period().isEmpty() ? "" : " · ") + "Quelle: " + source.describe());
        return new Place(exposure.country(), countries.brief(exposure.country()), exposure.percent(), what, note,
                source == null ? "" : source.url(), events.getOrDefault(exposure.country(), 0));
    }

    private static String running(int count) {
        return count == 1 ? "1 Vorgang" : count + " Vorgänge";
    }

    private static final class Cell extends WrappingCell<Place> {
        private final Label country = new Label();
        private final Label what = new Label();
        private final Label running = new Label();
        private final Label note = new Label();
        private final Region bar = new Region();
        private final StackPane track = new StackPane(bar);
        private double share;

        Cell() {
            super(new VBox(3));
            country.getStyleClass().add("case-title");
            what.getStyleClass().add("case-line");
            running.getStyleClass().add("case-chip");
            note.getStyleClass().add("report-origin");
            note.setWrapText(true);
            track.getStyleClass().add("place-track");
            track.setAlignment(Pos.CENTER_LEFT);
            track.setMinHeight(5);
            track.setMaxHeight(5);
            track.setPrefHeight(5);
            bar.getStyleClass().add("place-bar");
            track.widthProperty().addListener(observable -> size());
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox line = new HBox(8, country, running, gap, what);
            line.setAlignment(Pos.BASELINE_LEFT);
            country.setMinWidth(USE_PREF_SIZE);
            what.setMinWidth(USE_PREF_SIZE);
            content().getChildren().addAll(line, track, note);
        }

        private void size() {
            double width = Math.max(share > 0 ? 2 : 0, Math.round(track.getWidth() * Math.min(1, share)));
            bar.setMinWidth(width);
            bar.setPrefWidth(width);
            bar.setMaxWidth(width);
        }

        @Override void fill(Place place) {
            country.setText(place.country());
            what.setText(place.what());
            running.setText(ShareView.running(place.events()));
            running.setVisible(place.events() > 0);
            running.setManaged(place.events() > 0);
            note.setText(place.note());
            note.setVisible(!place.note().isEmpty());
            note.setManaged(!place.note().isEmpty());
            share = place.percent() == null ? 0 : place.percent() / 100;
            track.setVisible(place.percent() != null);
            track.setManaged(place.percent() != null);
            size();
            boolean link = !place.url().isEmpty();
            note.setCursor(link ? javafx.scene.Cursor.HAND : null);
            note.setTooltip(link ? new Tooltip(place.url()) : null);
            note.setOnMouseClicked(link ? event -> {
                MarketIntelUi.browse(place.url());
                event.consume();
            } : null);
        }
    }
}
