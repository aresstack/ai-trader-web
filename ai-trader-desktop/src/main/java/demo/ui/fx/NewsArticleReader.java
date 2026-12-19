package demo.ui.fx;

import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.domain.NewsHeadline;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

final class NewsArticleReader extends BorderPane implements AutoCloseable {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
            .withZone(ZoneId.systemDefault());
    private final ReadNewsArticle articles;
    private final Label headline = new Label();
    private final Label metadata = new Label();
    private final TextArea body = new TextArea();
    private NewsHeadline selected;
    private Task<String> activeTask;
    private long revision;
    private double fontSize = 13;
    private boolean closed;

    NewsArticleReader(ReadNewsArticle articles) {
        this.articles = articles;
        headline.setWrapText(true);
        headline.setStyle("-fx-font-weight: bold; -fx-font-size: 15px;");
        metadata.getStyleClass().add("muted");
        VBox header = new VBox(4, headline, metadata);
        header.setPadding(new Insets(8));
        body.setEditable(false);
        body.setWrapText(true);
        body.setPromptText("");
        body.setPrefRowCount(6);
        body.setMinHeight(65);
        body.setStyle("-fx-font-size: 13px;");
        body.addEventFilter(ScrollEvent.SCROLL, event -> {
            if (!event.isControlDown() || event.getDeltaY() == 0) return;
            fontSize = Math.max(9, Math.min(32, fontSize + Math.signum(event.getDeltaY())));
            body.setStyle("-fx-font-size: " + fontSize + "px;");
            event.consume();
        });
        setTop(header);
        setCenter(body);
        clear();
    }

    void select(NewsHeadline item) {
        if (closed || Objects.equals(selected, item)) return;
        selected = item;
        revision++;
        if (item == null) {
            clearDisplay();
            return;
        }
        headline.setText(item.headline());
        metadata.setText(DATE.format(item.time()) + "  |  " + item.source());
        body.clear();
        body.setPromptText("Artikel wird geladen …");
        if (activeTask == null) loadSelected();
    }

    /** The open article as shown: headline, source line and loaded text; empty while nothing is loaded. */
    java.util.Optional<String[]> printable() {
        if (selected == null || body.getText() == null || body.getText().isBlank()) return java.util.Optional.empty();
        return java.util.Optional.of(new String[]{headline.getText(), metadata.getText(), body.getText()});
    }

    /** True while no article text is shown, e.g. to disable "Artikel drucken". */
    javafx.beans.binding.BooleanBinding nothingToPrint() {
        return javafx.beans.binding.Bindings.createBooleanBinding(() -> printable().isEmpty(), body.textProperty());
    }

    void clear() {
        selected = null;
        revision++;
        clearDisplay();
    }

    private void clearDisplay() {
        headline.setText("");
        metadata.setText("");
        body.clear();
        body.setPromptText("");
    }

    private void loadSelected() {
        NewsHeadline requested = selected;
        if (closed || requested == null || activeTask != null) return;
        long requestedRevision = revision;
        Task<String> task = new Task<>() {
            @Override protected String call() {
                return articles.load(requested.id());
            }
        };
        activeTask = task;
        task.setOnSucceeded(event -> finish(task, requestedRevision, task.getValue(), null));
        task.setOnFailed(event -> finish(task, requestedRevision, null, task.getException()));
        Thread.ofVirtual().name("news-article").start(task);
    }

    private void finish(Task<String> task, long requestedRevision, String text, Throwable failure) {
        if (activeTask != task) return;
        activeTask = null;
        if (closed || selected == null) return;
        if (revision != requestedRevision) {
            loadSelected();
            return;
        }
        if (failure != null) {
            body.setPromptText("Artikel konnte nicht geladen werden: " + failure.getMessage());
            return;
        }
        if (text.isBlank()) {
            body.setPromptText("Kein Artikeltext verfügbar.");
            return;
        }
        body.setText(text);
        body.positionCaret(0);
        body.setScrollTop(0);
    }

    @Override public void close() {
        closed = true;
        clear();
        // Let the in-flight snapshot finish without interrupting the shared transport.
    }
}
