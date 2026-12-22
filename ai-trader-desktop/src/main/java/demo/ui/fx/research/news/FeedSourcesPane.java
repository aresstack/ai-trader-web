package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.feeds.FeedSource;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.Map;

/** Choice of the feeds that are read automatically: the bundled ones and the user's own addresses. */
public final class FeedSourcesPane extends VBox {
    private final FeedSettings settings;
    private final Map<String, CheckBox> boxes = new LinkedHashMap<>();
    private final TextArea own = new TextArea();

    public FeedSourcesPane(FeedSettings settings) {
        this.settings = settings;
        setSpacing(6);
        setId("feed-sources");
        getChildren().add(note("Diese Quellen werden von selbst gelesen, ohne Abonnement und ohne Schlüssel. "
                + "Übernommen werden nur Überschrift, Zeit und der Link zum Original."));
        for (FeedSource source : settings.bundled()) {
            CheckBox box = new CheckBox(source.label());
            box.setId("feed-" + source.id());
            box.setSelected(settings.enabled(source));
            boxes.put(source.id(), box);
            getChildren().addAll(box, note(source.terms()));
        }
        Label title = new Label("Eigene Feeds (eine Adresse je Zeile, optional „Name | Adresse“)");
        own.setId("feeds-own");
        own.setPrefRowCount(4);
        own.setText(FeedSettings.format(settings.own()));
        getChildren().addAll(title, own, note("Eine Adresse mit " + FeedSource.SYMBOL + " wird je Unternehmen mit dem "
                + "US-Symbol gelesen. Für eigene Feeds gelten die Bedingungen des jeweiligen Anbieters."));
    }

    private static Label note(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMaxWidth(520);
        label.getStyleClass().add("muted");
        return label;
    }

    /** Store the choice; an invalid address is reported by an {@link IllegalArgumentException} and nothing changes. */
    public void save() {
        Map<String, Boolean> enabled = new LinkedHashMap<>();
        boxes.forEach((id, box) -> enabled.put(id, box.isSelected()));
        settings.save(enabled, FeedSettings.parse(own.getText()));
    }
}
