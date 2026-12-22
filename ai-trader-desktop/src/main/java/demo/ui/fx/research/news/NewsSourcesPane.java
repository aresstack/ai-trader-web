package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsEvidence;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;
import javafx.geometry.Insets;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Where an article comes from: every source that carried it, the link to the publisher, what is
 * known about its time and to what it was related, and the similar reports bundled with it.
 * Articles are opened at the publisher in the system browser; their text is not copied.
 */
public final class NewsSourcesPane extends VBox {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneId.systemDefault());
    private Consumer<String> opener = MarketIntelUi::browse;

    public NewsSourcesPane() {
        setSpacing(3);
        setPadding(new Insets(8));
        setId("news-sources");
    }

    /** Replace the browser, e.g. in tests. */
    public void setOpener(Consumer<String> opener) {
        this.opener = opener;
    }

    /**
     * @param withTitle true when no article reader shows the headline, i.e. for an article of the
     *                  additional source only
     */
    public void show(NewsEntry entry, String sourceLabel, boolean withTitle) {
        getChildren().clear();
        if (entry == null) return;
        if (withTitle) {
            Label title = new Label(entry.headline().headline());
            title.setWrapText(true);
            title.setStyle("-fx-font-weight: bold; -fx-font-size: 15px;");
            getChildren().add(title);
        }
        getChildren().add(muted(String.join("  |  ", facts(entry, sourceLabel))));
        for (NewsEvidence evidence : entry.evidence()) getChildren().add(evidence(evidence, sourceLabel));
        if (!entry.similar().isEmpty()) {
            getChildren().add(muted("Ähnliche Berichte anderer Verlage:"));
            for (NewsEntry similar : entry.similar()) {
                for (NewsEvidence evidence : similar.evidence()) getChildren().add(evidence(evidence, sourceLabel));
            }
        }
    }

    private static List<String> facts(NewsEntry entry, String sourceLabel) {
        List<String> facts = new ArrayList<>();
        facts.add(entry.kind().label());
        facts.add(switch (entry.precision()) {
            case EXACT -> "veröffentlicht " + TIME.format(entry.headline().time());
            case DAY -> "veröffentlicht am " + DAY.format(entry.headline().time()) + ", Uhrzeit nicht angegeben";
            case OBSERVED -> "Veröffentlichungszeit nicht angegeben";
        });
        if (entry.firstSeen() != null) facts.add("zuerst gesehen " + TIME.format(entry.firstSeen()));
        if (!entry.language().isBlank()) facts.add("Sprache " + entry.language());
        facts.add(switch (entry.exclusivity()) {
            case COMDIRECT_ONLY -> "nur comdirect";
            case SHARED -> "comdirect und " + sourceLabel;
            case ADDITIONAL -> "zusätzlich über " + sourceLabel;
            case UNVERIFIED -> "nur " + sourceLabel + ", Abgleich mit comdirect unvollständig";
        });
        for (NewsLink link : entry.links()) {
            if (link.scope() == NewsScope.MARKET) facts.add("Gesamtmarkt");
            else facts.add(link.scope().label() + " " + link.key() + (link.certain() ? "" : " (Zuordnung unsicher)"));
        }
        return facts;
    }

    private javafx.scene.Node evidence(NewsEvidence evidence, String sourceLabel) {
        String source = evidence.provider().equals(NewsMerger.COMDIRECT) ? "comdirect" : sourceLabel;
        String text = source + (evidence.publisher().isBlank() ? "" : " · " + evidence.publisher())
                + (evidence.time() == null ? "" : " · " + TIME.format(evidence.time())) + " · " + evidence.title();
        if (evidence.url().isBlank()) return muted(text + " (Text im Lesebereich)");
        Hyperlink link = new Hyperlink(text);
        link.setWrapText(true);
        link.setTooltip(new Tooltip("Beim Herausgeber öffnen: " + evidence.url()));
        link.setOnAction(event -> opener.accept(evidence.url()));
        link.getProperties().put("url", evidence.url());
        return link;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("muted");
        return label;
    }

    /** Short text for the table column "Herkunft". */
    public static String origin(NewsEntry entry, String sourceLabel) {
        StringBuilder text = new StringBuilder(switch (entry.exclusivity()) {
            case COMDIRECT_ONLY -> "comdirect";
            case SHARED -> entry.carriedBy(NewsMerger.COMDIRECT) ? "comdirect + " + sourceLabel : sourceLabel + " · auch comdirect";
            case ADDITIONAL -> sourceLabel + " · zusätzlich";
            case UNVERIFIED -> sourceLabel + " · Abgleich offen";
        });
        if (entry.kind() == com.aresstack.aitrader.domain.news.NewsKind.BLOG) text.append(" · Blog");
        if (!entry.similar().isEmpty()) text.append(" · +").append(entry.similar().size()).append(" ähnlich");
        if (entry.uncertainLink()) text.append(" · Zuordnung unsicher");
        return text.toString();
    }


}
