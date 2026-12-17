package demo.ui.fx;

import javafx.beans.value.ObservableValue;

/** Expose a window title that follows the view content, e.g. "Chart – DAX". */
public interface TitledView {
    ObservableValue<String> titleProperty();
}
