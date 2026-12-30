package demo.ui.fx.world;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.domain.world.CaseReport;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/** The reports that belong to no event, day by day. */
final class LooseView extends BorderPane {
    private final IconButton back = new IconButton(Icons.ARROW_LEFT, "Zurück");
    private final Label course = new Label();
    private final ReportsView reports;

    LooseView(NewsInGerman german, Runnable onBack) {
        reports = new ReportsView(german);
        getStyleClass().add("case-view");
        setMinSize(0, 0);
        Label title = new Label("Einzelne Meldungen");
        title.getStyleClass().add("case-heading");
        course.getStyleClass().add("case-line");
        course.setWrapText(true);
        AdvisorMay.press(back).setOnAction(event -> onBack.run());
        VBox titles = new VBox(1, title, course);
        titles.setMinWidth(0);
        HBox.setHgrow(titles, Priority.ALWAYS);
        HBox head = new HBox(6, back, titles);
        head.setAlignment(Pos.TOP_LEFT);
        head.getStyleClass().add("case-head");
        setTop(head);
        setCenter(reports);
    }

    void showBack(boolean wanted, String where) {
        back.setVisible(wanted);
        back.setManaged(wanted);
        back.setTooltipText(where);
    }

    /** @param place the chosen country or region; empty for the whole world */
    void show(List<CaseReport> loose, String place, Instant now, ZoneId zone) {
        course.setText(CaseText.reports(loose.size()) + (place.isEmpty() ? "" : " zu " + place) + ", die zu keinem der Vorgänge gehören");
        reports.show("loose|" + place, loose, now, zone);
    }

    ReportsView reports() {
        return reports;
    }
}
