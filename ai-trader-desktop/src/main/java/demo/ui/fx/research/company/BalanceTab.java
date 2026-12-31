package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.BusinessTrend;
import com.aresstack.aitrader.application.briefing.FigureTable;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * What a company has earned, what it owns and what it owes, year by year. The last twelve months stand before the last
 * whole year as soon as there is something newer than that; where a company reports every three months the user can have
 * the quarters themselves.
 */
final class BalanceTab extends TabContent {
    private final Label answer = Bits.wrapped("", "card-answer"), lately = Bits.wrapped("", "second");
    private final VBox said = new VBox(3, answer, lately);
    private final ChoiceMenu<Boolean> span = new ChoiceMenu<Boolean>("Jahre oder Quartale").add(false, "Jahre").add(true, "Quartale");
    private final HBox top = new HBox(12, Bits.wide(said), span);
    private final FigureList figures = new FigureList();
    private final BorderPane root = new BorderPane(sheet(figures.list()));

    BalanceTab(CompanyPage page) {
        super(CompanyTab.BALANCE, page);
        figures.list().setId("company-balance-table");
        root.setId("company-balance");
        span.setId("company-balance-span");
        span.setOnChosen(page::quarters);
        said.setMinWidth(0);
        top.setAlignment(Pos.TOP_LEFT);
        top.getStyleClass().add("tab-top");
        root.setTop(new VBox(top, figures.head()));
    }

    @Override Region node() {
        return root;
    }

    @Override boolean show(CompanyAnswers answers) {
        if (answers.balance().isEmpty()) return false;
        BusinessTrend business = answers.business();
        answer.setText(business.finding());
        Bits.show(answer, !business.finding().isEmpty());
        lately.setText(BriefingText.unbroken(business.lately().text()));
        lately.setTooltip(business.lately().isEmpty() ? null : Bits.tooltip(business.lately().numbers()));
        Bits.show(lately, !business.lately().isEmpty());
        span.setWanted(page.quarters());
        Bits.show(span, !answers.quarters().isEmpty());
        Bits.show(top, answer.isManaged() || lately.isManaged() || span.isManaged());
        figures.show(table(answers), false, table(answers), quarters(answers) ? FigureTable.EMPTY : answers.expectations().table());
        return true;
    }

    private boolean quarters(CompanyAnswers answers) {
        return page.quarters() && !answers.quarters().isEmpty();
    }

    private FigureTable table(CompanyAnswers answers) {
        return quarters(answers) ? answers.quarters() : answers.balance();
    }

    @Override List<Mark> marks(CompanyAnswers answers) {
        return figures.marks(table(answers), "");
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
