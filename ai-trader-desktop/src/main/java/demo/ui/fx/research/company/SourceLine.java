package demo.ui.fx.research.company;

import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Pos;
import javafx.scene.control.Label;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The last line of a window: how old its content is and where it comes from, with a way to the page there. In a narrow
 * window the source is said in the tooltip only, whole instead of cut.
 */
final class SourceLine extends FitRow {
    private static final DateTimeFormatter STAND = DateTimeFormatter.ofPattern("d. MMMM, HH:mm", Locale.GERMAN).withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter STAND_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN).withZone(ZoneId.systemDefault());

    private final Clock clock;
    private final Label stand = Bits.whole("", "small"), source = Bits.whole("", "small"), reading = Bits.wrapped("", "small");
    private final IconButton page = new IconButton(Icons.WEB, "Auf der Seite der Quelle ansehen");
    private String url = "", more = "";

    SourceLine(Clock clock) {
        super(4);
        this.clock = clock;
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("company-foot");
        page.setFocusTraversable(false);
        page.setOnAction(event -> MarketIntelUi.browse(url));
        getChildren().addAll(stand, givesWay(source, 4), Bits.wide(reading), Bits.space(), page);
        show(TabContent.Origin.NONE, "");
    }

    /** @param going what is being read just now, in one sentence; empty when nothing is */
    void show(TabContent.Origin origin, String going) {
        String at = origin.at() == null ? "" : "Stand " + stand(origin.at()), from = plain(origin.source());
        boolean quiet = going.isEmpty();
        // Without a date the source stands first and stays.
        stand.setText(at.isEmpty() ? from : at);
        source.setText(at.isEmpty() || from.isBlank() ? "" : "· " + from);
        reading.setText(going);
        url = origin.url();
        Bits.show(stand, quiet);
        Bits.show(source, quiet && !source.getText().isEmpty());
        Bits.show(reading, !quiet);
        Bits.show(page, quiet && !url.isBlank());
        Bits.show(this, !quiet || !stand.getText().isBlank());
        tell();
    }

    /** More about it, for whoever rests on it. */
    void explain(String text) {
        more = text;
        tell();
    }

    private void tell() {
        String all = (stand.getText() + " " + source.getText()).strip();
        String text = more.isBlank() ? all : all.isEmpty() ? more : all + "\n" + more;
        for (Label label : new Label[]{stand, source}) label.setTooltip(text.isBlank() ? null : Bits.tooltip(text));
    }

    private String stand(Instant at) {
        // The clock only matters while it is still fresh.
        return Duration.between(at, clock.instant()).toDays() < 7 ? STAND.format(at) + " Uhr" : STAND_YEAR.format(at);
    }

    /** The provider the way the user knows it. */
    static String plain(String source) {
        return source.replace("Comdirect Informer", "comdirect").replace("SEC EDGAR", "US-Börsenaufsicht SEC");
    }
}
