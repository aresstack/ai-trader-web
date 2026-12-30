package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.domain.ideas.TradeIdea;

/** What the user calls whoever wrote an idea down: the program's own rules, or one of the advisors. */
final class IdeaAuthors {
    private IdeaAuthors() {
    }

    static String name(String id) {
        if (TradeIdea.RULES.equals(id)) return "Regeln";
        return Advisor.staff().stream().filter(advisor -> advisor.id().equals(id)).findFirst().map(Advisor::name).orElse(id);
    }
}
