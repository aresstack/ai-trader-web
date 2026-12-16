package demo.ui.fx;

import demo.ui.fx.window.WindowManager;
import javafx.application.Application;
import javafx.stage.Stage;

public final class AiTraderApplication extends Application {
    private demo.ui.fx.connection.ConnectionController connection;

    @Override public void stop() {
        if (connection != null) connection.close();
    }

    @Override public void start(Stage stage) {
        var settings = new com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings();
        var vault = new com.aresstack.aitrader.adapter.keepass.KeePassLoginVault(
                java.nio.file.Path.of(System.getProperty("user.home"), ".ai-trader", "keepass"),
                settings, new demo.ui.fx.connection.FxKeePassPairingCallback(stage));
        var locatorSettings = new com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings();
        var settingsDialog = new demo.ui.fx.connection.LoginSettingsDialog(settings, vault, locatorSettings);
        var broker = new com.aresstack.aitrader.adapter.comdirect.ComdirectConnection(vault, locatorSettings, settings::headless);
        connection = new demo.ui.fx.connection.ConnectionController(broker);
        var overview = new com.aresstack.aitrader.application.MarketOverview(
                broker.instrumentSearchPort(), broker.listingPort(), broker.historicalDataPort(),
                broker.marketDataPort(), broker.newsPort());
        var liveNews = new com.aresstack.aitrader.application.LiveNews(broker.newsPort());
        WindowManager windows = new WindowManager(new DesktopViews(overview, liveNews,
                new com.aresstack.aitrader.application.ReadNewsArticle(broker.newsArticlePort()), connection));
        new MainWindow(windows, connection, () -> settingsDialog.show(stage)).show(stage);
        if (getParameters().getRaw().contains("--live-news")) {
            javafx.application.Platform.runLater(() -> windows.openOrFocus(ViewId.NEWS));
        }
        if (getParameters().getRaw().contains("--smoke-test")) {
            javafx.application.Platform.runLater(() -> verifyViews(stage, windows));
        }
    }

    private void verifyViews(Stage stage, WindowManager windows) {
        try {
            windows.openOrFocus(ViewId.NEWS);
            windows.openOrFocus(ViewId.CHART);
            windows.openOrFocus(ViewId.ORDER);
            windows.openOrFocus(ViewId.WATCHLIST);
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            var dock = (demo.ui.fx.window.DockPane) ((javafx.scene.layout.BorderPane)
                    stage.getScene().getRoot()).getCenter();
            if (!stage.isShowing() || dock.getChildren().size() != 4) {
                throw new IllegalStateException("Expected four open widgets.");
            }
            System.out.println("JAVA_FX_SMOKE_OK: news, history chart, order preparation, watchlist");
            windows.closeAll();
            stage.close();
            javafx.application.Platform.exit();
        } catch (Exception failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
