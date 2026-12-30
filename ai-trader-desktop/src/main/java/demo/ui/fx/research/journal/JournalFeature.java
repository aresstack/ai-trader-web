package demo.ui.fx.research.journal;

import com.aresstack.aitrader.adapter.demo.app.DemoJournal;
import com.aresstack.aitrader.adapter.local.journal.JsonJournalStore;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.journal.Journal;
import com.aresstack.aitrader.application.journal.JournalSources;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalNote;
import demo.ui.fx.DemoMode;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Entry point of the trading journal: every trade with its reason and outcome. It fills itself from the practice accounts,
 * the orders of the real depot and the bank's files. See docs/domain/handelstagebuch.md.
 */
public final class JournalFeature {
    /** Among what one looks at, after the chart and the news. */
    private static final int MENU = 390;

    private JournalFeature() {
    }

    public static void install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        JournalFeed feed = new JournalFeed(context);
        DemoJournal demo = DemoMode.active() ? new DemoJournal(setup.environment().clock()) : null;
        Supplier<List<JournalExecution>> files = () -> {
            List<JournalExecution> all = new ArrayList<>(JournalSources.imported(context.trading().history().trades(), feed::product));
            if (demo != null) all.addAll(demo.executions());
            return all;
        };
        Journal journal = new Journal(new JsonJournalStore(setup.folder("journal").resolve("journal.json")),
                setup.services().findOr(CurrencyRates.class, CurrencyRates.none()), files, setup.environment().worker());
        if (demo != null) journal.onChange(() -> demo.notes().forEach((id, written) -> {
            if (journal.trade(id).filter(trade -> trade.note().why().isEmpty() && trade.note().lesson().isEmpty() && !written.isEmpty()).isPresent())
                journal.note(id, note -> new JournalNote(written.why(), written.lesson(), null, note.stop(), note.target()));
        }));
        JournalDesk desk = new JournalDesk(journal, setup.environment().clock(), () -> setup.services().find(ActiveDesk.class), feed::close);
        setup.services().provide(JournalDesk.class, desk);
        setup.views().panel(PanelKind.JOURNAL, (state, panelContext, workspace) -> new JournalPanel(panelContext, workspace, desk, Staff::voice));
        setup.services().find(InstrumentActions.class).ifPresent(actions -> actions.register("journal", MENU, target -> desk.latest(target.instrument()).map(trade -> {
            MenuItem item = new MenuItem(trade.closed() ? "Im Handelstagebuch zeigen" : "Warum gekauft? Ins Handelstagebuch …");
            item.setOnAction(event -> desk.show(trade.id()));
            return List.of(item);
        }).orElse(List.of())));
        JournalTools.register(setup.tools(), desk);
        feed.follow(journal);
    }
}
