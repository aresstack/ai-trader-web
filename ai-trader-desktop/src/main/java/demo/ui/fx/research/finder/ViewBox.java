package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.ui.CompactComboBox;
import javafx.scene.control.Tooltip;

import java.util.List;
import java.util.function.Consumer;

/** What a search window shows: every product on the share, or only the ones that fit what the user expects of it. */
public final class ViewBox extends CompactComboBox<ViewBox.View> {
    /** The two views, in the order they are offered. */
    public enum View {
        LIST("Ganze Liste"), SUGGESTIONS("Vorschläge");

        private final String label;

        View(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private boolean filling;

    public ViewBox(FinderKind kind, Consumer<View> chosen) {
        super(View::label);
        String all = "Alle " + (kind == FinderKind.WARRANTS ? "Optionsscheine" : "Zertifikate") + " zur Aktie, gefiltert nur nach dem, was du selbst einstellst.",
                some = "Du sagst, was du von der Aktie erwartest, und siehst, was dazu passt und was es bringt.";
        setId("finder-shows");
        // The sentences in the list are wider than what stands in the box.
        setPrefWidth(120);
        setAccessibleText("Ansicht");
        setTooltip(new Tooltip(View.LIST.label() + ": " + all + "\n" + View.SUGGESTIONS.label() + ": " + some));
        setCellFactory(list -> new ExplainedEntry<>() {
            @Override Explained explain(View view) {
                return new Explained(view.label(), view == View.LIST ? all : some, "", true);
            }
        });
        getItems().setAll(List.of(View.values()));
        valueProperty().addListener((observable, before, view) -> {
            if (!filling && view != null) chosen.accept(view);
        });
    }

    /** Shows which one it is without telling anybody. */
    public void show(View view) {
        filling = true;
        setValue(view);
        filling = false;
    }
}
