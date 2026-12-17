package demo.ui.fx.design;

import javafx.application.Application;

/** Plain launcher so the preview runs from the class path without a JavaFX module path. */
public final class DesignPreview {
    private DesignPreview() {
    }

    public static void main(String[] args) {
        Application.launch(DesignPreviewApp.class, args);
    }
}
