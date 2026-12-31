package demo.ui.fx.panel;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.present.Setting;
import demo.ui.fx.ui.InstrumentCodeLink;
import demo.ui.fx.ui.WindowTitle;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * What every window that shows an instrument has before its name in the title bar: the {@link WindowChain} and the
 * instrument's code. A click on the code turns it into a search field in its place, until the user chooses an
 * instrument or turns to something else; a window without an instrument has the field there from the start. A window
 * that can also be narrowed to a place or a line of business, such as the news, shows that behind the code. While it shows
 * something that is not about the instrument, the code is left out.
 */
final class InstrumentTitle extends HBox implements WindowTitle.Lead {
    private final WindowChain chain;
    private final ScopeChips chips;
    private final InstrumentCodeLink code;
    private final CompactInstrumentSearch search;
    /** The instrument by the name people know it by. */
    private final UnaryOperator<Instrument> known;
    /** The share behind the warrant the code stands for, while the window shows that one, and what it has to do with it. */
    private final ReadOnlyStringWrapper subject = new ReadOnlyStringWrapper(""), explanation = new ReadOnlyStringWrapper("");
    /** Belongs to the code and gives way with it; null for none. */
    private Node beside;
    /** The code gave way to the search field. */
    private boolean searching;
    /** What the window shows is about the instrument, so the title names it. */
    private boolean named = true;
    private final ReadOnlyBooleanWrapper naming = new ReadOnlyBooleanWrapper(true);
    /** The scene watched for the user turning to something else. */
    private Scene watched;
    /** After the release, not on the press: the bar gets narrower again, and a button in it must not slip away under the mouse. */
    private final EventHandler<MouseEvent> releasedElsewhere = event -> {
        if (!within(event.getTarget())) Platform.runLater(this::leave);
    };
    private final ChangeListener<Node> focusElsewhere = (observable, before, owner) -> {
        if (!within(owner)) leave();
    };

    /**
     * @param known  the instrument by the name people know it by
     * @param search what the user looks for another instrument with; {@code onChosen} gets the one chosen
     * @param links  knows what a warrant or a certificate refers to
     */
    InstrumentTitle(WindowChain chain, ScopeChips chips, CompactInstrumentSearch search, UnaryOperator<Instrument> known,
                    ProductLinks links, Consumer<Instrument> onChosen) {
        super(2);
        this.chain = chain;
        this.chips = chips;
        this.code = new InstrumentCodeLink(this::choose, links);
        this.search = search.inTitle();
        this.known = known;
        getStyleClass().add("instrument-title");
        setAlignment(Pos.CENTER_LEFT);
        search.field().setAccessibleText(Setting.INSTRUMENT);
        search.setOnChosen(instrument -> {
            leave();
            onChosen.accept(instrument);
        });
        search.finder().setOnCancelled(this::leave);
        // Two quick clicks in here are not a double click on the bar, which would maximize the window.
        addEventHandler(MouseEvent.MOUSE_CLICKED, Event::consume);
        sceneProperty().addListener((observable, before, scene) -> leave());
        getChildren().addAll(chain, chips);
        chips.naming().addListener(observable -> arrange());
        arrange();
    }

    InstrumentCodeLink code() {
        return code;
    }

    CompactInstrumentSearch search() {
        return search;
    }

    /** Turns the code into the search field, ready to type in. */
    void choose() {
        if (!searching && getScene() != null) {
            searching = true;
            arrange();
            watched = getScene();
            watched.addEventFilter(MouseEvent.MOUSE_RELEASED, releasedElsewhere);
            watched.focusOwnerProperty().addListener(focusElsewhere);
        }
        search.focus();
    }

    /** Shows the code again; without a choice the window keeps the instrument it has. */
    private void leave() {
        search.hide();
        if (watched != null) {
            watched.removeEventFilter(MouseEvent.MOUSE_RELEASED, releasedElsewhere);
            watched.focusOwnerProperty().removeListener(focusElsewhere);
            watched = null;
        }
        if (!searching) return;
        searching = false;
        search.field().clear();
        boolean focused = getScene() != null && within(getScene().getFocusOwner());
        arrange();
        // Else the focus would go to whatever comes next in the window.
        if (focused && code.getParent() == this) code.requestFocus();
    }

    private void arrange() {
        List<Node> wanted = new ArrayList<>();
        if (searching || named && code.instrument() == null) wanted.add(search);
        else if (named) {
            wanted.add(code);
            if (beside != null) wanted.add(beside);
        }
        // The chain and the chips stay in their place, or one of them would lose the focus or its menu.
        List<Node> between = getChildren().subList(1, getChildren().size() - 1);
        if (!between.equals(wanted)) {
            between.clear();
            between.addAll(wanted);
        }
        naming.set(!wanted.isEmpty() || chips.naming().get());
    }

    /** Whether the title names the instrument; it should not while the window shows something that is not about it. */
    void setNamed(boolean about) {
        named = about;
        arrange();
    }

    boolean named() {
        return named;
    }

    /** Something that belongs to the code, directly behind it. */
    void setBeside(Node node) {
        beside = node;
        arrange();
    }

    private boolean within(Object target) {
        Node node = target instanceof Node inside ? inside : null;
        while (node != null && node != search) node = node.getParent();
        return node != null;
    }

    WindowChain chain() {
        return chain;
    }

    ScopeChips chips() {
        return chips;
    }

    /** Shows how the window is linked now. */
    void apply(PanelState updated) {
        chain.apply(updated);
        chips.apply(updated);
    }

    /** The instrument the window shows or waits for; null for none. */
    void show(Instrument instrument) {
        code.show(instrument == null ? null : known.apply(instrument));
        arrange();
    }

    /** What the window shows when it is not the instrument itself, and why; both empty when it is. */
    void about(String name, String why) {
        subject.set(name);
        explanation.set(why);
    }

    @Override public ObservableValue<Boolean> naming() {
        return naming.getReadOnlyProperty();
    }

    @Override public ObservableValue<String> subject() {
        return subject.getReadOnlyProperty();
    }

    @Override public ObservableValue<String> explanation() {
        return explanation.getReadOnlyProperty();
    }

    void close() {
        chain.close();
        chips.close();
        leave();
    }
}
