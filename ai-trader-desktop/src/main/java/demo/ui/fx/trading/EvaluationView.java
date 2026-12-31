package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.Dialog;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Looking back at the security in focus: what a strategy would have brought there in euro, and what selling in another
 * way would have changed. The bookings and the replays with every setting are one step away, see {@link RecordsView}.
 */
public final class EvaluationView extends BorderPane implements AutoCloseable {
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final TradingWorkbench workbench;
    private final TryOutPage strategy;
    private Dialog<Void> records;
    private final ChangeListener<TradingWorkbench.Asked<TradingWorkbench.TryOutRequest>> wished = (observable, before, wish) -> take(wish);

    /** @param chosen what the user has chosen in the window: the share that is looked at, or a warrant on it; {@code null} for nothing */
    public EvaluationView(DesktopContext context, FxWorkspace workspace, Supplier<Instrument> chosen) {
        this.context = context;
        this.workspace = workspace;
        workbench = TradingWorkbench.of(context);
        strategy = new TryOutPage(context, workspace, chosen);
        getStyleClass().add("evaluation-view");
        setId("evaluation-view");
        setCenter(strategy);
        workbench.tryOutAskedProperty().addListener(wished);
        take(workbench.tryOutAskedProperty().get());
    }

    private void take(TradingWorkbench.Asked<TradingWorkbench.TryOutRequest> wish) {
        if (wish == null || !wish.desk().same(workspace)) return;
        workbench.tryOutAskedProperty().set(null);
        strategy.wish(wish.request());
    }

    /** @param selected a share or an index, never a product on one: the frame around this window hands over what is behind it */
    public void showInstrument(Instrument selected, Listing venue) {
        strategy.showInstrument(selected, venue);
    }

    /** What belongs into the menu of the window. */
    public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        if (context.research().find(TraderProfiles.class).isPresent()) items.add(TraderProfilePane.menuItem(context.research(), this));
        MenuItem books = new MenuItem("Buchungen und genaue Rücktests …");
        books.setId("evaluation-records");
        books.setOnAction(action -> openRecords());
        items.add(books);
        return items;
    }

    private void openRecords() {
        if (records != null && records.isShowing()) records.getDialogPane().getScene().getWindow().requestFocus();
        else records = RecordsView.open(this, context, workspace);
    }

    Presentable presentable() {
        return strategy.presentation();
    }

    TryOutPage strategy() {
        return strategy;
    }

    @Override public void close() {
        workbench.tryOutAskedProperty().removeListener(wished);
        strategy.close();
    }
}
