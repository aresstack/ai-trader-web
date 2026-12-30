package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import demo.ui.fx.research.briefing.Bits;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/** What a company has earned, what it owns and what it owes, year by year. */
final class BalanceTab extends TabContent {
    private final Label answer = Bits.wrapped("", "card-answer");
    private final VBox top = new VBox(answer);
    private final FigureList figures = new FigureList();
    private final BorderPane root = new BorderPane(sheet(figures.list()));

    BalanceTab(CompanyPage page) {
        super(CompanyTab.BALANCE, page);
        figures.list().setId("company-balance-table");
        root.setId("company-balance");
        top.getStyleClass().add("tab-top");
        root.setTop(new VBox(top, figures.head()));
    }

    @Override Region node() {
        return root;
    }

    @Override boolean show(CompanyAnswers answers) {
        if (answers.balance().isEmpty()) return false;
        String finding = answers.business().finding();
        answer.setText(finding);
        Bits.show(top, !finding.isEmpty());
        figures.show(answers.balance(), false, answers.balance(), answers.expectations().table());
        return true;
    }

    @Override List<Mark> marks(CompanyAnswers answers) {
        return figures.marks(answers.balance(), "");
    }

    @Override String what() {
        return "Geschäftszahlen";
    }

    @Override String none(CompanyAnswers answers) {
        return "Zu dieser Firma sind keine Geschäftszahlen bekannt.";
    }

    @Override BriefingFacts.Part<?> part() {
        return BriefingFacts.COMPANY;
    }

    @Override Origin origin(CompanyAnswers answers) {
        return answers.figuresFrom();
    }
}
