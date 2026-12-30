package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.adapter.browser.WebBrowser;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;

/**
 * The browser the program uses for the broker login, the Informer pages and Python. A choice holds at once. A
 * browser that is not installed is listed but greyed out, neither the mouse nor the keyboard can take it.
 */
public final class BrowserChoiceBox extends ComboBox<WebBrowser> {
    private final BrowserChoice choice;

    public BrowserChoiceBox() {
        this(BrowserChoice.get());
    }

    BrowserChoiceBox(BrowserChoice choice) {
        this.choice = choice;
        setId("browser-choice");
        getItems().setAll(choice.offered());
        setCellFactory(list -> new Entry(true));
        setButtonCell(new Entry(false));
        setValue(choice.chosen());
        valueProperty().addListener((observable, before, browser) -> take(before, browser));
    }

    private void take(WebBrowser before, WebBrowser browser) {
        if (browser == null || browser.equals(choice.chosen())) return;
        if (browser.installed()) choice.choose(browser);
        else setValue(before);
    }

    private static final class Entry extends ListCell<WebBrowser> {
        private final boolean inList;

        private Entry(boolean inList) {
            this.inList = inList;
        }

        @Override protected void updateItem(WebBrowser browser, boolean empty) {
            super.updateItem(browser, empty);
            boolean shown = !empty && browser != null;
            boolean installed = shown && browser.installed();
            setText(!shown ? null : installed || !inList ? browser.label() : browser.label() + " (nicht installiert)");
            setDisable(inList && shown && !installed);
        }
    }
}
