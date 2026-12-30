package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.Expectations;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import demo.ui.fx.research.briefing.Bits;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** What analysts expect the company to earn in the years to come, and whether they have become more or less confident. */
final class ForecastTab extends TabContent {
    private final Label answer = Bits.wrapped("", "card-answer");
    private final VBox top = new VBox(answer);
    private final FigureList figures = new FigureList();
    private final Label turned = Bits.wrapped("", "second");
    private final VBox heading = new VBox(2, Bits.wrapped("So haben sich die Schätzungen geändert", "part-title"), turned);
    private final FigureList.Changes changes = new FigureList.Changes();
    private final VBox revisions = new VBox(heading, changes.head(), changes.list());
    private final ScrollPane root = sheet(new VBox(top, figures.head(), figures.list(), revisions));

    ForecastTab(CompanyPage page) {
        super(CompanyTab.FORECAST, page);
        root.setId("company-forecast");
        figures.list().setId("company-forecast-table");
        changes.list().setId("company-revisions-table");
        top.getStyleClass().add("tab-top");
        heading.getStyleClass().add("part-head");
    }

    @Override Region node() {
        return root;
    }

    @Override boolean show(CompanyAnswers answers) {
        Expectations expected = answers.expectations();
        if (expected.isEmpty()) return false;
        answer.setText(expected.sentence());
        Bits.show(top, !expected.sentence().isEmpty());
        boolean table = !expected.table().isEmpty();
        Bits.show(figures.head(), table);
        Bits.show(figures.list(), table);
        if (table) figures.show(expected.table(), true, answers.balance(), expected.table());
        turned.setText(expected.revisions().sentence());
        Bits.show(turned, !expected.revisions().sentence().isEmpty());
        Bits.show(revisions, !expected.revisions().isEmpty());
        if (!expected.revisions().isEmpty()) changes.show(expected.revisions());
        return true;
    }

    @Override List<Mark> marks(CompanyAnswers answers) {
        List<Mark> marks = new ArrayList<>(figures.marks(answers.expectations().table(), ""));
        marks.addAll(changes.marks(answers.expectations().revisions()));
        return marks;
    }

    @Override String what() {
        return "Prognosen";
    }

    @Override String none(CompanyAnswers answers) {
        return "Für diese Firma gibt es keine Schätzungen von Analysten.";
    }

    @Override BriefingFacts.Part<?> part() {
        return BriefingFacts.COMPANY;
    }

    @Override Origin origin(CompanyAnswers answers) {
        return answers.figuresFrom();
    }
}
