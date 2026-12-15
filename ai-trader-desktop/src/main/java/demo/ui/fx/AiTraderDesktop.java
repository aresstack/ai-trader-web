package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.DemoMarketData;
import com.aresstack.aitrader.application.MarketOverview;
import demo.ui.fx.window.WindowManager;
import javafx.application.Application;
import javafx.stage.Stage;

public final class AiTraderDesktop extends Application {
    @Override
    public void start(Stage stage) {
        DemoMarketData demo = new DemoMarketData();
        MarketOverview overview = new MarketOverview(demo, demo, demo);
        WindowManager windows = new WindowManager(new DemoViews(overview));
        new MainWindow(windows).show(stage);
        if (getParameters().getRaw().contains("--smoke-test")) {
            javafx.application.Platform.runLater(() -> verifyViews(stage, windows));
        }
    }

    private void verifyViews(Stage stage, WindowManager windows) {
        try {
            windows.openOrFocus(ViewId.NEWS);
            windows.openOrFocus(ViewId.CHART);
            windows.openOrFocus(ViewId.ORDER);
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            var root = (javafx.scene.layout.BorderPane) stage.getScene().getRoot();
            var dock = (demo.ui.fx.window.DockPane) root.getCenter();
            if (!stage.isShowing() || dock.getChildren().size() != 3) {
                throw new IllegalStateException("Expected three open demo widgets");
            }
            System.out.println("JAVA_FX_SMOKE_OK: news, candlesticks, order form");
            windows.closeAll();
            stage.close();
            javafx.application.Platform.exit();
        } catch (Exception failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
