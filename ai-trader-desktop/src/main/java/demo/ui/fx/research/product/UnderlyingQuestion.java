package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductLink.State;
import demo.ui.fx.search.InstrumentFinder;
import demo.ui.fx.ui.CompactComboBox;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Asks what moves a warrant or a certificate where nobody could tell: one of several that fit is chosen from a list,
 * any other is found by name, ISIN or WKN. Asked once; the answer counts in the whole program. While there is nothing
 * to ask it takes no room.
 */
public final class UnderlyingQuestion extends VBox implements AutoCloseable {
    private final ProductLinks links;
    private final CompactComboBox<Instrument> choice = new CompactComboBox<>(UnderlyingQuestion::named);
    private final TextField search = new TextField();
    private final InstrumentFinder finder;
    private ProductLink link;
    /** The user wants another underlying than the one that is known. */
    private boolean correcting;
    private boolean filling;

    /** @param name what the two fields are found by in the scene, followed by {@code -choice} and {@code -search} */
    public UnderlyingQuestion(ProductLinks links, MarketOverview overview, Executor worker, String name) {
        super(6);
        this.links = Objects.requireNonNull(links, "links");
        getStyleClass().add("underlying-question");
        choice.setPromptText("Basiswert wählen");
        choice.setId(name + "-choice");
        choice.setOnAction(event -> {
            if (!filling && choice.getValue() != null) choose(choice.getValue());
        });
        search.setId(name + "-search");
        search.setPromptText("Basiswert: Name, ISIN oder WKN");
        finder = new InstrumentFinder(search, overview, worker, this::place, (found, shift, alt) -> choose(found));
        getChildren().addAll(choice, search);
        show(null);
    }

    /** Asks about this product as far as something is open; null for nothing to ask. */
    public void show(ProductLink next) {
        boolean other = link == null || next == null || !link.instrument().id().equals(next.instrument().id());
        if (other) {
            correcting = false;
            search.clear();
        }
        link = next;
        List<Instrument> several = next != null && next.state() == State.AMBIGUOUS ? next.candidates() : List.of();
        boolean others = !several.isEmpty() && !choice.getItems().equals(several);
        if (other || others) {
            // What was answered for one product is no answer for the next, even where the same two shares fit.
            filling = true;
            if (others) choice.getItems().setAll(several);
            choice.setValue(null);
            filling = false;
        }
        arrange();
    }

    /** Opens the search for another underlying than the one that is known, or takes it away again. */
    void correct() {
        correcting = !correcting;
        arrange();
        if (search.isVisible()) search.requestFocus();
    }

    private void choose(Instrument underlying) {
        correcting = false;
        search.clear();
        arrange();
        if (link != null) links.choose(link.instrument(), underlying);
    }

    private void arrange() {
        State state = link == null ? State.ITSELF : link.state();
        visible(choice, state == State.AMBIGUOUS);
        visible(search, state == State.UNKNOWN || correcting);
        visible(this, choice.isVisible() || search.isVisible());
    }

    private void place(Popup hits, Region content) {
        var bounds = search.localToScreen(search.getBoundsInLocal());
        if (bounds == null) return;
        content.setPrefWidth(Math.max(360, bounds.getWidth()));
        hits.show(search, bounds.getMinX(), bounds.getMaxY() + 4);
    }

    /** Takes the hits off the screen. */
    void hide() {
        finder.hide();
    }

    @Override public void close() {
        hide();
        link = null;
    }

    private static String named(Instrument candidate) {
        String key = !candidate.isin().isEmpty() ? candidate.isin() : candidate.wkn();
        return key.isEmpty() || candidate.name().contains(key) ? candidate.name() : candidate.name() + " (" + key + ")";
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }
}
