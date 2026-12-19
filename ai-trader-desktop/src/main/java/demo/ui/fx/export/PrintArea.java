package demo.ui.fx.export;

import javafx.print.PageLayout;

/** Printable area of one page in points (1/72 inch). */
public record PrintArea(double width, double height) {
    /** A4 portrait with 1.5 cm margins, used for the preview when no printer is installed. */
    public static final PrintArea A4 = new PrintArea(595 - 2 * 42.5, 842 - 2 * 42.5);

    public PrintArea {
        if (width < 100 || height < 100) throw new IllegalArgumentException("Print area too small: " + width + "×" + height);
    }

    public static PrintArea of(PageLayout layout) {
        return layout == null ? A4 : new PrintArea(layout.getPrintableWidth(), layout.getPrintableHeight());
    }
}
