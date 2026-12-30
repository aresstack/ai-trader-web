package demo.ui.fx.research.trader;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

/**
 * "Mein Handel" on one small card: what the user trades, how long, and how much one trade may cost. Every
 * change applies at once, in every window that suggests, sizes or explains a trade; there is nothing to save.
 *
 * <p>Any window can offer it: {@link #menuItem} for its menu, {@link #open} beside a field that shows a value
 * from here, or the pane itself as part of a page. The settings have the same fields on a page of their own.
 */
public final class TraderProfilePane extends VBox implements AutoCloseable {
    private final GridPane form = new GridPane();
    private final Subscription following;

    public TraderProfilePane(TraderProfiles profiles) {
        super(8);
        getStyleClass().add("trader-profile");
        Label title = new Label("Mein Handel");
        title.getStyleClass().add("heading");
        form.setHgap(12);
        form.setVgap(6);
        TraderFields fields = new TraderFields(profiles.current(), profiles::change);
        for (TraderFields.Field field : fields.all()) row(field);
        getChildren().addAll(title, form);
        // Enter leaves an amount, so that it is seen to be taken over; the card itself has no button for that.
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER && event.getTarget() instanceof TextField) form.requestFocus();
        });
        following = profiles.onChange(profile -> {
            if (Platform.isFxApplicationThread()) fields.show(profile);
            else Platform.runLater(() -> fields.show(profiles.current()));
        });
    }

    /** The entry for a window's menu; opens the card below the anchor, usually the menu button. */
    public static MenuItem menuItem(ResearchServices services, Node anchor) {
        MenuItem item = new MenuItem("Mein Handel …");
        item.setId("trader-profile-open");
        item.setDisable(services.find(TraderProfiles.class).isEmpty());
        item.setOnAction(event -> services.find(TraderProfiles.class).ifPresent(profiles -> open(anchor, profiles)));
        return item;
    }

    /** Shows the card below a control until the user clicks elsewhere or presses Escape. */
    public static Popup open(Node anchor, TraderProfiles profiles) {
        TraderProfilePane pane = new TraderProfilePane(profiles);
        pane.getStyleClass().add("search-popup");
        Popup popup = new Popup();
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        popup.getContent().add(pane);
        popup.setOnHidden(event -> pane.close());
        var bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds != null) popup.show(anchor, bounds.getMinX(), bounds.getMaxY() + 2);
        return popup;
    }

    @Override public void close() {
        following.close();
    }

    private void row(TraderFields.Field field) {
        int row = form.getRowCount();
        Region control = field.control();
        Label label = new Label(field.name());
        label.getStyleClass().add("muted");
        label.setMinWidth(Region.USE_PREF_SIZE);
        label.setLabelFor(control);
        label.setTooltip(new Tooltip(field.explanation()));
        form.add(label, 0, row);
        form.add(control, 1, row);
        if (control instanceof MenuButton || control instanceof ComboBoxBase) control.setMaxWidth(Double.MAX_VALUE);
    }
}
