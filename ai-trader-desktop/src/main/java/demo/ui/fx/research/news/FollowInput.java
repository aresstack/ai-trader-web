package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds.Engine;
import com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds.Suggestion;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The strip in which the user orders the news on a topic: words to search for or the address of a feed or a web page in
 * one field, and nothing else that has to be filled in. What was ordered is read once before it counts; until then the
 * strip stays, and says why when nothing came of it.
 */
final class FollowInput extends VBox {
    static final double WIDTH = 452;
    /** What somebody copies from the address bar of a browser, with or without its beginning. */
    private static final Pattern ADDRESS = Pattern.compile("(?i)(https?://|feed:(//)?|www\\.)\\S+|[\\w-]+(\\.[\\w-]+)+/\\S*");

    /** A country whose news a search is asked for. */
    private record Edition(String label, String language, String country) {
    }

    private static final List<Edition> EDITIONS = List.of(new Edition("Deutschland", "de", "DE"), new Edition("USA", "en", "US"),
            new Edition("Großbritannien", "en", "GB"));

    /** What came of an order. Told on the JavaFX thread, also when the strip has gone meanwhile. */
    interface Answer {
        /** The user follows this now, or did so already. */
        void followed(NewsSubscription order);

        /** Nothing came of it and the strip is not there any more to say so. */
        void refused(String why);
    }

    private final NewsSubscriptions orders;
    private final Answer answer;
    private final Runnable close;
    private final TextField what = new TextField();
    private final ChoiceMenu<String> engine = new ChoiceMenu<>("Wo gesucht wird");
    private final ChoiceMenu<Edition> edition = new ChoiceMenu<>("Aus welchem Land die Nachrichten kommen");
    private final StackPane enginePlace = new StackPane(engine), editionPlace = new StackPane(edition);
    private final Tooltip engineOff = new Tooltip("Von einer Webseite wird ihr eigener Feed gelesen."), editionOff = new Tooltip();
    private final MenuButton suggestions = new MenuButton("Vorschläge");
    private final Button follow = new Button("Verfolgen");
    private final Label message = new Label();
    private boolean busy, gone;

    /** @param close takes the strip off the screen */
    FollowInput(NewsSubscriptions orders, String topic, Answer answer, Runnable close) {
        super(9);
        this.orders = orders;
        this.answer = answer;
        this.close = close;
        getStyleClass().add("follow-input");
        setPrefWidth(WIDTH);
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);
        Label title = new Label("Thema verfolgen");
        title.getStyleClass().add("follow-title");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        IconButton away = new IconButton(Icons.CLOSE, "Schließen", "Esc");
        away.setOnAction(event -> close.run());
        HBox head = new HBox(Ui.GAP, title, gap, away);
        head.setAlignment(Pos.CENTER_LEFT);

        what.setId("follow-what");
        what.setPromptText("Suchwörter oder Adresse einer Webseite");
        what.setText(topic == null ? "" : topic.strip());
        what.textProperty().addListener(observable -> {
            say("", false);
            arrange();
        });
        what.setOnAction(event -> follow());
        engine.setId("follow-engine");
        engine.entries(orders.feeds().engines().stream().map(one -> new ChoiceMenu.Entry<>(one.id(), one.label(), "", one.terms())).toList());
        engine.setOnChosen(chosen -> arrange());
        edition.setId("follow-edition");
        for (Edition one : EDITIONS) edition.add(one, one.label());
        suggestions.setId("follow-suggestions");
        suggestions.getStyleClass().add("choice-menu");
        suggestions.setFocusTraversable(false);
        suggestions.setMinWidth(Region.USE_PREF_SIZE);
        suggestions.setTooltip(new Tooltip("Feeds bekannter Verlage"));
        suggestions.setOnShowing(event -> suggest());
        suggestions.setDisable(orders.feeds().suggestions().isEmpty());
        suggest();
        follow.setId("follow-go");
        follow.getStyleClass().addAll("primary", "follow-go");
        follow.setMinWidth(Region.USE_PREF_SIZE);
        follow.setOnAction(event -> follow());
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        HBox choices = new HBox(Ui.GAP, enginePlace, editionPlace, suggestions, between, follow);
        choices.setAlignment(Pos.CENTER_LEFT);

        message.setId("follow-message");
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        message.managedProperty().bind(message.visibleProperty());
        getChildren().addAll(head, what, choices, message);
        say("", false);
        arrange();
    }

    /** To where the user types; what was proposed is replaced by the first letter. */
    void focus() {
        what.requestFocus();
        what.selectAll();
    }

    /** The strip has left the screen; an order on its way still gets its answer. */
    void gone() {
        gone = true;
    }

    private Engine chosenEngine() {
        return orders.feeds().engines().stream().filter(one -> one.id().equals(engine.value())).findFirst().orElseThrow();
    }

    /** Greys out what does not count for what is typed in. */
    private void arrange() {
        boolean address = isAddress(what.getText());
        off(enginePlace, engine, address, engineOff);
        Engine asked = chosenEngine();
        boolean everywhere = everywhere(asked);
        editionOff.setText(address ? engineOff.getText() : asked.label() + " sucht in allen Ländern zugleich.");
        off(editionPlace, edition, address || everywhere, editionOff);
        follow.setDisable(busy || what.getText().isBlank());
    }

    /** A control that is greyed out gets no mouse; what holds it says why. */
    private static void off(StackPane place, Node control, boolean off, Tooltip why) {
        control.setDisable(off);
        if (off) Tooltip.install(place, why);
        else Tooltip.uninstall(place, why);
    }

    /** Whether a search service answers the same for every country. */
    private boolean everywhere(Engine asked) {
        return EDITIONS.stream().map(one -> orders.feeds().searchAddress(asked.id(), "x", one.language(), one.country())).distinct().count() == 1;
    }

    /** What publishers offer; one the user follows already is greyed out. */
    private void suggest() {
        Map<String, NewsSubscription> running = orders.list().stream().collect(Collectors.toMap(order -> order.address().toLowerCase(Locale.ROOT), order -> order, (one, other) -> one));
        suggestions.getItems().setAll(orders.feeds().suggestions().stream().map(one -> item(one, running.containsKey(one.address().toLowerCase(Locale.ROOT)))).toList());
    }

    private MenuItem item(Suggestion one, boolean running) {
        MenuItem item = new MenuItem(one.label() + "  ·  " + one.topic());
        item.setDisable(running);
        MenuTips.tip(item, running ? "Das verfolgst du schon." : one.address() + "\n" + sentence(one.terms()));
        item.setOnAction(event -> order(() -> orders.subscribeFeed(one.address(), one.label(), "", NewsSubscription.USER)));
        return item;
    }

    private static String sentence(String text) {
        return text.isEmpty() ? "" : text.substring(0, 1).toUpperCase(Locale.GERMAN) + text.substring(1);
    }

    static boolean isAddress(String text) {
        return ADDRESS.matcher(text.strip()).matches();
    }

    /** The address as it is read: always over a secure connection, whatever was copied. */
    static String address(String text) {
        String address = text.strip().replaceFirst("(?i)^feed:(?=https?://)", "").replaceFirst("(?i)^(http|feed)://", "https://");
        return address.toLowerCase(Locale.ROOT).startsWith("https://") ? address : "https://" + address.replaceFirst("(?i)^feed:", "");
    }

    private void follow() {
        String wanted = what.getText().strip();
        if (wanted.isEmpty() || busy) return;
        if (isAddress(wanted)) {
            order(() -> orders.subscribeFeed(address(wanted), "", "", NewsSubscription.USER));
            return;
        }
        String asked = engine.value();
        Edition from = edition.wanted();
        order(() -> orders.subscribeSearch(asked, wanted, from.language(), from.country(), "", "", NewsSubscription.USER));
    }

    /** Reads the address once in the background; only what answered is followed. */
    private void order(Supplier<NewsSubscription> wish) {
        if (busy) return;
        busy = true;
        arrange();
        say("Wird gelesen", false);
        Thread.ofVirtual().name("news-follow").start(() -> {
            NewsSubscription order = null;
            String refused = "";
            try {
                order = wish.get();
            } catch (NewsSubscriptions.AlreadyOrdered there) {
                order = there.subscription();
            } catch (RuntimeException failure) {
                refused = failure.getMessage() == null || failure.getMessage().isBlank() ? "Die Adresse ist nicht lesbar." : failure.getMessage();
            }
            NewsSubscription done = order;
            String why = refused;
            Platform.runLater(() -> answered(done, why));
        });
    }

    private void answered(NewsSubscription done, String why) {
        busy = false;
        if (done != null) {
            close.run();
            answer.followed(done);
        } else if (gone) {
            answer.refused(why);
        } else {
            say(why, true);
            arrange();
            what.requestFocus();
        }
    }

    private void say(String text, boolean trouble) {
        message.setText(text);
        message.setVisible(!text.isEmpty());
        message.getStyleClass().remove("follow-refused");
        if (trouble) message.getStyleClass().add("follow-refused");
    }
}
