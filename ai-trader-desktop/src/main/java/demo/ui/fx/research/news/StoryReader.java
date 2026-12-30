package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.HeadlineLanguage;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.HeadlineReader;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.application.news.story.NewsReport.Place;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryTimes;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.DoubleConsumer;

/**
 * The open story: what happened in German and, one click away, as it was written, what the prices of the securities it is
 * about made of it, the text as far as it may be read here, and every publisher with the way to its page.
 */
final class StoryReader extends BorderPane {
    static final double SMALLEST = 10, LARGEST = 24;

    /** What the open story needs to know beyond what a row does. */
    interface Voice extends StoryRow.Voice {
        /** The securities whose prices tell most about the story; the others stand below them, see {@link #values}. */
        List<ReactionTable.Entry> measured(NewsStory story);

        /** Whether a price that is not known yet may still come. */
        boolean awaited(NewsStory story);
    }

    private final Voice voice;
    private final ArticleTexts texts;
    private final NewsInGerman german;
    private final Label notice = StoryRow.notice();
    private final Label kind = new Label();
    private final Label title = new Label();
    private final Hyperlink language = new Hyperlink();
    private final ReactionTable reactions;
    private final FlowPane values = new FlowPane(12, 4);
    private final VBox brief = new VBox(3);
    private final Hyperlink inGerman = new Hyperlink("Kurz auf Deutsch");
    private final TextFlow body = new TextFlow();
    private final Label note = new Label();
    private final Hyperlink onward = new Hyperlink();
    private final Label why = new Label();
    private final Label filed = new Label();
    private final Label sourcesTitle = new Label("Quellen");
    private final GridPane sources = new GridPane();
    private final VBox page = new VBox(9);
    private final ScrollPane scroll = new ScrollPane(page);
    private final EmptyState empty = new EmptyState(Icons.NEWS, "Wähle links eine Meldung.");
    private final HBox actions = new HBox(2);
    private final Region gap = new Region();
    private NewsStory story;
    private ArticleTexts.Text text = ArticleTexts.Text.NONE;
    private boolean original;
    private boolean loading;
    private double size;
    private DoubleConsumer onSize = value -> { };

    /** @param size the text size the user chose last */
    StoryReader(Voice voice, ArticleTexts texts, NewsInGerman german, double size) {
        this.voice = voice;
        reactions = new ReactionTable(voice);
        this.texts = texts;
        this.german = german;
        setId("news-reader");
        getStyleClass().add("story-reader");
        kind.getStyleClass().add("story-kind");
        title.getStyleClass().add("story-headline");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        language.setId("news-original");
        language.setOnAction(event -> {
            original = !original;
            write();
        });
        inGerman.setId("news-in-german");
        inGerman.setOnAction(event -> german.wishSummary(HeadlineReader.plain(text.report().title()), text.text()));
        brief.getStyleClass().add("story-brief");
        note.getStyleClass().add("story-note");
        note.setWrapText(true);
        onward.setId("news-onward");
        why.getStyleClass().add("story-note");
        why.setWrapText(true);
        why.setMinHeight(Region.USE_PREF_SIZE);
        filed.getStyleClass().add("story-note");
        filed.setWrapText(true);
        filed.setMinHeight(Region.USE_PREF_SIZE);
        sourcesTitle.getStyleClass().add("story-section");
        sources.setHgap(10);
        sources.setVgap(3);
        page.getStyleClass().add("story-page");
        page.getChildren().addAll(new HBox(8, notice, kind), title, language, reactions, values, brief, inGerman, body, note, onward, why, filed, sourcesTitle, sources);
        for (Node part : page.getChildren()) part.managedProperty().bind(part.visibleProperty());
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinSize(0, 0);
        scroll.addEventFilter(ScrollEvent.SCROLL, event -> {
            if (!event.isControlDown() || event.getDeltaY() == 0) return;
            resize(this.size + Math.signum(event.getDeltaY()));
            onSize.accept(this.size);
            event.consume();
        });
        body.setOnMouseClicked(event -> scroll.requestFocus());
        actions.getStyleClass().add("story-actions");
        HBox.setHgrow(gap, Priority.ALWAYS);
        setTop(actions);
        setCenter(new StackPane(empty, scroll));
        setMinSize(0, 0);
        resize(size);
        show(null);
    }

    /** The buttons in the line above the text: to the left the ways through the list, to the right what can be done with the story. */
    void setActions(List<IconButton> ways, List<IconButton> deeds) {
        actions.getChildren().clear();
        actions.getChildren().addAll(ways);
        actions.getChildren().add(gap);
        actions.getChildren().addAll(deeds);
    }

    /** Opens a story; the text of one that is open already stays and is not asked for again. */
    void show(NewsStory shown) {
        boolean same = story != null && shown != null && (shown.holds(story.id()) || story.holds(shown.id()));
        boolean otherLead = same && !shown.lead().id().equals(story.lead().id());
        story = shown;
        empty.setVisible(shown == null);
        scroll.setVisible(shown != null);
        if (shown == null) {
            texts.forget();
            return;
        }
        if (!same) {
            original = false;
            scroll.setVvalue(0);
        }
        if (!same || otherLead && text.text().isEmpty()) {
            text = ArticleTexts.Text.NONE;
            loading = texts.read(shown, found -> {
                loading = false;
                text = found;
                write();
            });
        }
        write();
    }

    /** Asks again for a text that could not be had, e.g. after the login. */
    void readAgain() {
        if (story == null || loading || !text.text().isEmpty()) return;
        NewsStory asked = story;
        loading = texts.read(asked, found -> {
            loading = false;
            if (found.text().isEmpty() && found.note().isEmpty()) return;
            text = found;
            write();
        });
        write();
    }

    Optional<NewsStory> story() {
        return Optional.ofNullable(story);
    }

    /** Writes everything again, e.g. because a translation came in. */
    void write() {
        if (story == null) return;
        String shown = voice.title(story);
        String written = voice.original(story);
        boolean translated = !written.isEmpty();
        String when = StoryTimes.full(story.time(), story.lead().precision(), voice.now(), voice.zone());
        if (story.lead().precision() == NewsTimePrecision.OBSERVED) when = "zuerst gesehen: " + when;
        kind.setText((story.label().isEmpty() ? "" : story.label() + " · ") + (story.rumour() ? "Gerücht · " : "") + when);
        notice.setVisible(story.mandatory());
        notice.setManaged(story.mandatory());
        title.setText(original && translated ? written : shown);
        language.setVisible(translated);
        language.setText(original ? "Auf Deutsch" : "Original");
        List<ReactionTable.Entry> measured = voice.measured(story);
        reactions.setVisible(!measured.isEmpty());
        reactions.show(measured, voice.awaited(story));
        List<StoryValues.Value> others = voice.values(story);
        values.setVisible(!others.isEmpty());
        while (values.getChildren().size() > others.size()) values.getChildren().removeLast();
        while (values.getChildren().size() < others.size()) values.getChildren().add(new ValueTag(voice, false));
        for (int k = 0; k < others.size(); k++) ((ValueTag) values.getChildren().get(k)).show(story, others.get(k));
        writeText();
        why.setText(story.reasons().isEmpty() ? "" : (story.important() ? "Wichtig: " : "") + String.join(", ", story.reasons()));
        why.setVisible(!story.reasons().isEmpty());
        filed.setText("Rubriken bei comdirect: " + String.join(", ", story.categories()));
        filed.setVisible(!story.categories().isEmpty());
        writeSources();
    }

    private void writeText() {
        String teaser = HeadlineReader.plain(story.lead().title()).equalsIgnoreCase(story.teaser().strip()) ? "" : story.teaser();
        String words = text.text().isEmpty() ? teaser : text.text();
        body.setVisible(!words.isBlank());
        if (!words.equals(body.getUserData())) {
            body.setUserData(words);
            Text run = new Text(words);
            run.getStyleClass().add("story-text");
            body.getChildren().setAll(run);
        }
        Optional<String> summary = text.text().isEmpty() ? Optional.empty() : german.summary(text.text());
        brief.setVisible(summary.isPresent());
        summary.ifPresent(short_ -> {
            Label caption = new Label("Kurz auf Deutsch");
            caption.getStyleClass().add("story-section");
            Label sentences = new Label(short_);
            sentences.setWrapText(true);
            sentences.setMinHeight(Region.USE_PREF_SIZE);
            sentences.getStyleClass().add("story-text");
            brief.getChildren().setAll(caption, sentences);
        });
        boolean foreign = !text.text().isEmpty() && text.report() != null && german.on() && HeadlineLanguage.foreign(text.text());
        inGerman.setVisible(foreign && summary.isEmpty());
        String obstacle = german.obstacle();
        inGerman.setDisable(!obstacle.isEmpty());
        inGerman.setTooltip(new Tooltip(obstacle.isEmpty() ? "Höchstens drei Sätze, geschrieben von deinem Sprachmodell. Zählt zur Tagesgrenze." : obstacle));
        note.setText(loading ? "Der Artikel wird geladen" : text.note());
        note.setVisible(!note.getText().isEmpty());

        Optional<Place> page = (text.report() == null ? Optional.<Place>empty() : text.report().page()).or(story::page);
        onward.setVisible(page.isPresent());
        page.ifPresent(place -> {
            onward.setText((text.text().isEmpty() ? "Weiterlesen bei " : "Zum Artikel bei ") + site(place));
            onward.setTooltip(new Tooltip(place.url()));
            onward.setOnAction(event -> MarketIntelUi.browse(place.url()));
        });
    }

    /** Every place it was reported at, with who wrote it and when; one alone is told by the lines above. */
    private void writeSources() {
        sources.getChildren().clear();
        int line = 0;
        for (NewsReport report : story.reports()) {
            String said = original ? HeadlineReader.plain(report.title()) : german.headline(report.title()).orElse(HeadlineReader.plain(report.title()));
            for (Place place : report.places()) sources.addRow(line++, cells(report, place, said));
        }
        sourcesTitle.setVisible(line > 1);
        sources.setVisible(line > 1);
    }

    private Node[] cells(NewsReport report, Place place, String said) {
        Label time = new Label(StoryTimes.brief(report.time(), report.precision(), voice.now(), voice.zone()));
        time.getStyleClass().add("story-time");
        time.setMinWidth(Region.USE_PREF_SIZE);
        String name = place.publisher().isEmpty() ? site(place) : place.publisher();
        Region who;
        if (place.url().isEmpty()) {
            who = new Label(name);
        } else {
            Hyperlink link = new Hyperlink(name);
            link.setOnAction(event -> MarketIntelUi.browse(place.url()));
            link.setTooltip(new Tooltip(place.url()));
            who = link;
        }
        who.setMinWidth(Region.USE_PREF_SIZE);
        Label words = new Label(said);
        words.setWrapText(true);
        words.setMinWidth(0);
        words.getStyleClass().add("story-said");
        GridPane.setHgrow(words, Priority.ALWAYS);
        GridPane.setValignment(time, VPos.TOP);
        GridPane.setValignment(who, VPos.TOP);
        return new Node[] {time, who, words};
    }

    /** Whose page a link opens: the broker's, the publisher's, or that of the address when nobody is named. */
    private static String site(Place place) {
        String host = "";
        try {
            host = java.net.URI.create(place.url()).getHost();
        } catch (IllegalArgumentException odd) {
            // An address the browser may still open.
        }
        host = host == null ? "" : host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
        if (host.equals("comdirect.de")) return "comdirect";
        return !place.publisher().isEmpty() ? place.publisher() : host.isEmpty() ? "der Quelle" : host;
    }

    /** Scrolls a page on, or back; false when there is no more to scroll. */
    boolean scroll(boolean down) {
        double room = page.getHeight() - scroll.getViewportBounds().getHeight();
        if (story == null || room <= 1) return false;
        double at = scroll.getVvalue() * room;
        double to = Math.max(0, Math.min(room, at + (down ? 1 : -1) * Math.max(40, scroll.getViewportBounds().getHeight() - 40)));
        if (Math.abs(to - at) < 1) return false;
        scroll.setVvalue(to / room);
        return true;
    }

    void resize(double wanted) {
        double next = Math.max(SMALLEST, Math.min(LARGEST, wanted));
        if (next == size) return;
        size = next;
        page.setStyle("-fx-font-size: " + size + "px;");
    }

    /** Called with the size the user gave the text with the mouse wheel. */
    void setOnSize(DoubleConsumer handler) {
        onSize = handler;
    }

    /** The open article as it reads: headline, source line and text; empty while there is no text. */
    Optional<String[]> printable() {
        String words = body.getUserData() instanceof String string ? string : "";
        if (story == null || words.isBlank()) return Optional.empty();
        return Optional.of(new String[]{title.getText(), kind.getText() + " · " + String.join(", ", story.publishers()), words});
    }

    /** Headline, text as far as it is shown, and the link, for another program. */
    void copy() {
        if (story == null) return;
        List<String> parts = new ArrayList<>(List.of(title.getText()));
        if (body.getUserData() instanceof String words && !words.isBlank()) parts.add(words);
        story.page().ifPresent(place -> parts.add(place.url()));
        ClipboardContent content = new ClipboardContent();
        content.putString(String.join("\n\n", parts));
        Clipboard.getSystemClipboard().setContent(content);
    }
}
