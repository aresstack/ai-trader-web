package demo.ui.fx.livetrading;

import com.aresstack.aitrader.application.livetrading.AcceptancePreview;
import com.aresstack.aitrader.application.livetrading.LiveTrading;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.livetrading.BankApproval;
import com.aresstack.aitrader.domain.livetrading.BankChallenge;
import com.aresstack.aitrader.domain.livetrading.QuoteCapabilities;
import com.aresstack.aitrader.domain.livetrading.QuotePartner;
import com.aresstack.aitrader.domain.livetrading.QuoteRequest;
import com.aresstack.aitrader.domain.livetrading.QuoteState;
import com.aresstack.aitrader.domain.livetrading.QuoteStatus;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.ZoneId;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * LiveTrading section of the order ticket: non-binding quote requests and, only where the broker
 * acceptance is enabled, a separate preview → confirmation → bank approval flow.
 */
public final class LiveTradingView extends TitledPane implements AutoCloseable {
    private final LiveTrading trading;
    private final Supplier<Optional<OrderDraft>> draft;
    private final Supplier<String> instrumentName;
    private final Executor worker;
    private final ZoneId zone = ZoneId.systemDefault();
    private final ComboBox<QuotePartner> partner = new ComboBox<>();
    private final Button request = new Button("Preisanfrage");
    private final Button accept = new Button("Annehmen …");
    private final Label quote = new Label();
    private final Label state = new Label();
    private final Label preview = new Label();
    private final Button confirm = new Button("Verbindlich bestätigen");
    private final Button discard = new Button("Verwerfen");
    private final PasswordField tan = new PasswordField();
    private final Button release = new Button("Freigeben");
    private final Label challengeText = new Label();
    private final VBox acceptanceBox;
    private final VBox approvalBox;
    private final Timeline ticker;
    private QuoteCapabilities capabilities;
    private QuoteState current;
    private AcceptancePreview shownPreview;
    private BankChallenge challenge;
    private long version;
    private boolean closed;

    public LiveTradingView(LiveTrading trading, Supplier<Optional<OrderDraft>> draft, Supplier<String> instrumentName,
                           Executor worker) {
        this.trading = trading;
        this.draft = draft;
        this.instrumentName = instrumentName;
        this.worker = worker;
        setText("LiveTrading (Preisanfrage)");
        setExpanded(false);
        setAnimated(false);
        setId("livetrading");
        partner.setId("livetrading-partner");
        request.setId("livetrading-request");
        accept.setId("livetrading-accept");
        quote.setId("livetrading-quote");
        state.setId("livetrading-state");
        preview.setId("livetrading-preview");
        request.setTooltip(new Tooltip("Unverbindlichen Preis anfragen; es wird nichts gekauft oder verkauft"));
        accept.setTooltip(new Tooltip(trading.acceptanceAvailable() ? "Vorschau der verbindlichen Annahme anzeigen"
                : "Annahme gesperrt. Das Programm sendet noch keine echten Geschäfte an die Bank."));
        partner.setPromptText("Handelspartner");
        request.setOnAction(event -> request());
        accept.setOnAction(event -> showPreview());
        confirm.setOnAction(event -> confirmPreview());
        discard.setOnAction(event -> resetAcceptance());
        release.setOnAction(event -> release());
        tan.setPromptText("TAN");
        quote.setWrapText(true);
        state.setWrapText(true);
        state.getStyleClass().add("caption");
        preview.setWrapText(true);
        preview.getStyleClass().add("review-box");
        challengeText.setWrapText(true);
        approvalBox = new VBox(4, challengeText, new HBox(6, tan, release));
        acceptanceBox = new VBox(6, preview, new HBox(6, confirm, discard), approvalBox);
        show(acceptanceBox, false);
        HBox actions = new HBox(6, partner, request, accept);
        actions.setAlignment(Pos.CENTER_LEFT);
        VBox content = new VBox(6, actions, quote, state, acceptanceBox);
        content.setPadding(new Insets(6));
        setContent(content);
        ticker = new Timeline(new KeyFrame(Duration.millis(500), event -> tick()));
        ticker.setCycleCount(Timeline.INDEFINITE);
        ticker.play();
        listingChanged(null);
    }

    /** Load the partners for a new listing; any previous quote no longer applies. */
    public void listingChanged(Listing listing) {
        long requested = ++version;
        current = null;
        capabilities = null;
        resetAcceptance();
        quote.setText("");
        partner.getItems().clear();
        if (listing == null) {
            state.setText("Handelsplatz auswählen.");
            updateButtons();
            return;
        }
        state.setText("Prüfe LiveTrading-Fähigkeit …");
        CompletableFuture.supplyAsync(() -> trading.capabilities(listing), worker).whenComplete((result, failure) ->
                Platform.runLater(() -> {
                    if (closed || version != requested) return;
                    capabilities = failure == null ? result : QuoteCapabilities.none(listing);
                    partner.getItems().setAll(capabilities.partners());
                    if (!partner.getItems().isEmpty()) partner.getSelectionModel().selectFirst();
                    state.setText(capabilities.available() ? "" : "Für diesen Handelsplatz ist kein LiveTrading verfügbar.");
                    updateButtons();
                }));
        updateButtons();
    }

    /** Order inputs changed: a running acceptance must start again from a fresh preview. */
    public void draftChanged() {
        resetAcceptance();
    }

    private void request() {
        if (capabilities == null) return;
        Optional<OrderDraft> value = draft.get();
        if (value.isEmpty()) return;
        resetAcceptance();
        CompletableFuture<QuoteState> answer;
        try {
            answer = trading.request(value.get(), partner.getValue(), capabilities);
        } catch (IllegalArgumentException refused) {
            state.setText(refused.getMessage());
            return;
        }
        long requested = version;
        current = QuoteState.pending(QuoteRequest.of(value.get(), partner.getValue(), trading.now()));
        render();
        answer.thenAccept(result -> Platform.runLater(() -> {
            if (closed || version != requested) return;
            current = result;
            render();
        }));
    }

    private void showPreview() {
        if (current == null) return;
        try {
            shownPreview = trading.preview(current);
        } catch (IllegalStateException refused) {
            state.setText(refused.getMessage());
            return;
        }
        challenge = null;
        preview.setText(LiveTradingText.preview(shownPreview, instrumentName.get(), zone));
        show(acceptanceBox, true);
        show(approvalBox, false);
        confirm.setDisable(false);
    }

    private void confirmPreview() {
        AcceptancePreview confirmed = shownPreview;
        if (confirmed == null) return;
        long started = version;
        confirm.setDisable(true);
        CompletableFuture.supplyAsync(() -> trading.requestApproval(confirmed, confirmed.confirm(trading.now())), worker)
                .whenComplete((result, failure) -> Platform.runLater(() -> {
                    if (closed || version != started || shownPreview != confirmed) return;
                    if (failure != null) {
                        state.setText(message(failure));
                        resetAcceptance();
                        return;
                    }
                    challenge = result;
                    challengeText.setText(result.instruction().isBlank() ? "Freigabe der Bank eingeben."
                            : result.instruction());
                    tan.clear();
                    show(approvalBox, true);
                }));
    }

    private void release() {
        AcceptancePreview confirmed = shownPreview;
        BankChallenge issued = challenge;
        if (confirmed == null || issued == null || tan.getText().isBlank()) return;
        BankApproval approval = new BankApproval(issued.id(), tan.getText());
        long started = version;
        tan.clear();
        release.setDisable(true);
        CompletableFuture.supplyAsync(() -> trading.accept(confirmed, issued, approval), worker)
                .whenComplete((result, failure) -> Platform.runLater(() -> {
                    release.setDisable(false);
                    if (closed) return;
                    QuoteState outcome = failure == null ? result : confirmed.state().with(QuoteStatus.FAILED,
                            "Annahmestatus unbekannt (" + message(failure) + "). Orderbuch prüfen.");
                    if (version != started) {
                        // The ticket moved to another listing; report the old outcome without replacing the new state.
                        state.setText("Frühere Annahme: " + LiveTradingText.status(outcome, trading.now(), zone));
                        return;
                    }
                    resetAcceptance();
                    current = outcome;
                    render();
                }));
    }

    private void resetAcceptance() {
        shownPreview = null;
        challenge = null;
        tan.clear();
        preview.setText("");
        show(acceptanceBox, false);
        updateButtons();
    }

    private void tick() {
        if (current == null) return;
        QuoteState refreshed = trading.refresh(current);
        if (refreshed != current) {
            current = refreshed;
            if (refreshed.status() != QuoteStatus.OFFERED) resetAcceptance();
        }
        render();
    }

    private void render() {
        if (current == null) return;
        quote.setText(LiveTradingText.quote(current, zone));
        state.setText(LiveTradingText.status(current, trading.now(), zone));
        updateButtons();
    }

    private void updateButtons() {
        boolean available = capabilities != null && capabilities.available();
        boolean pending = current != null && current.status() == QuoteStatus.PENDING;
        boolean finished = current != null && current.status() == QuoteStatus.ACCEPTED;
        request.setDisable(!available || pending || finished);
        partner.setDisable(!available || pending);
        request.setText(current == null || pending ? "Preisanfrage" : "Neue Preisanfrage");
        accept.setDisable(!trading.acceptanceAvailable() || current == null || !current.tradeableAt(trading.now())
                || shownPreview != null);
    }

    private static void show(javafx.scene.Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static String message(Throwable failure) {
        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
        return cause.getMessage() == null ? "Vorgang fehlgeschlagen." : cause.getMessage();
    }

    @Override public void close() {
        closed = true;
        version++;
        ticker.stop();
    }
}
