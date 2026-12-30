package demo.ui.fx.ui;

import javafx.beans.property.ReadOnlyBooleanProperty;

/** What stands before a window's name in its title bar ({@link WindowTitle}) and does not always name something. */
public interface TitleLead {
    /** Whether it names something now; only then a dash sets it apart from the window's name. */
    ReadOnlyBooleanProperty naming();
}
