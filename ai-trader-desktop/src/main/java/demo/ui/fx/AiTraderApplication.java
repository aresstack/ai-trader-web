package demo.ui.fx;

import demo.ui.fx.window.WindowManager;
import javafx.application.Application;
import javafx.stage.Stage;

public final class AiTraderApplication extends Application {
    private demo.ui.fx.connection.ConnectionController connection;
    private demo.ui.fx.account.AccountOverviewController accountOverview;

    @Override public void stop() {
        if (accountOverview != null) accountOverview.close();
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
        accountOverview = new demo.ui.fx.account.AccountOverviewController(broker.accountDataPort(), connection);
        var overview = new com.aresstack.aitrader.application.MarketOverview(
                broker.instrumentSearchPort(), broker.listingPort(), broker.historicalDataPort(),
                broker.marketDataPort(), broker.newsPort());
        var liveNews = new com.aresstack.aitrader.application.LiveNews(broker.newsPort());
        WindowManager windows = new WindowManager(new DesktopViews(overview, liveNews,
                new com.aresstack.aitrader.application.ReadNewsArticle(broker.newsArticlePort()), connection,
                accountOverview));
        new MainWindow(windows, connection, accountOverview, () -> settingsDialog.show(stage)).show(stage);
        if (getParameters().getRaw().contains("--inspect-account-schema")) {
            connection.stateProperty().addListener((observable, oldState, newState) -> {
                if (newState == demo.ui.fx.connection.ConnectionController.State.CONNECTED) {
                    windows.openOrFocus(ViewId.DEPOT);
                    Thread probe = new Thread(() -> {
                        try {
                            System.out.println("SANITIZED_SCHEMA_BEGIN");
                            System.out.print(broker.inspectAccountStructure());
                            System.out.println("SANITIZED_SCHEMA_END");
                        } catch (RuntimeException failure) {
                            System.out.println("SANITIZED_SCHEMA_ERROR");
                        }
                    }, "account-schema-probe");
                    probe.setDaemon(true);
                    probe.start();
                } else if (oldState == demo.ui.fx.connection.ConnectionController.State.CONNECTING
                        && newState == demo.ui.fx.connection.ConnectionController.State.DISCONNECTED) {
                    String detail = connection.messageProperty().get();
                    String category = detail != null && detail.contains("Headless") ? "headless"
                            : detail != null && detail.contains("KeePass") ? "keepass"
                            : detail != null && detail.contains("Browser") ? "browser"
                            : detail != null && detail.contains("TBMX") ? "transport" : "other";
                    System.out.println("SANITIZED_SCHEMA_LOGIN_FAILED: " + category);
                    windows.closeAll();
                    stage.close();
                    javafx.application.Platform.exit();
                }
            });
            javafx.application.Platform.runLater(connection::connect);
        }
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
            windows.openOrFocus(ViewId.DEPOT);
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            var dock = (demo.ui.fx.window.DockPane) ((javafx.scene.layout.BorderPane)
                    stage.getScene().getRoot()).getCenter();
            if (!stage.isShowing() || dock.getChildren().size() != 5) {
                throw new IllegalStateException("Expected five open widgets.");
            }
            System.out.println("JAVA_FX_SMOKE_OK: news, history chart, order preparation, watchlist, portfolio");
            windows.closeAll();
            stage.close();
            javafx.application.Platform.exit();
        } catch (Exception failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
