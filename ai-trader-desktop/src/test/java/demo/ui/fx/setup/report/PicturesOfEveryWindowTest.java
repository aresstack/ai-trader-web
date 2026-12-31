package demo.ui.fx.setup.report;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.research.ResearchPanels;
import demo.ui.fx.research.journal.JournalDesk;
import demo.ui.fx.settings.MemoryPreferences;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Opens every window of the program, with a depot of numbers nobody else has, and looks for what can still be read in the
 * pictures of a problem report: how many pieces the user has, what they are worth, what they are called, what was traded
 * before and how much a trade may cost. A new window that shows such a number says so with {@link Confidential#mark}.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PicturesOfEveryWindowTest {
    static {
        MemoryPreferences.use();
    }

    /** The most the user puts into one trade. */
    private static final int STAKE = 7313;
    private static final Pattern EUROS = Pattern.compile("(\\d{1,3}(?:\\.\\d{3})*)(?:,\\d+)?[ \\u00a0]?€");

    @TempDir Path home;
    private final Set<String> amounts = ConcurrentHashMap.newKeySet();
    /** How the names of the user's securities begin, and how the reports of the day call two of them. */
    private final Set<String> names = new TreeSet<>(Set.of("Lumoptic", "Marlowick"));
    private final Set<String> readable = new TreeSet<>(), covered = new TreeSet<>();
    private UserSecurities securities;

    @Test void nothingTellsWhatTheUserHas() throws Exception {
        try (DemoDesk desk = DemoDesk.start(home, "2026-03-02T11:30:00Z")) {
            int pieces = 1733;
            for (AccountPosition position : positions(desk)) {
                desk.account().position(TradingFixtures.ACCOUNT, position.instrumentId(), Integer.toString(pieces), position.averageCost().toPlainString());
                pieces += 1007;
            }
            securities = onFx(() -> {
                var portfolio = desk.context().accountOverview().portfolioProperty();
                portfolio.addListener((observable, before, now) -> remember(now));
                remember(portfolio.get());
                return new UserSecurities(desk.context(), desk.perspectives());
            });
            await("the depot has the new numbers", () -> amounts.contains("1.733"));
            List<Instrument> held = new ArrayList<>();
            for (AccountPosition position : positions(desk)) held.add(desk.context().overview().instrument(position.instrumentId()).orElseThrow());
            for (Instrument instrument : held) names.add(start(instrument.name()));
            desk.context().research().find(TraderProfiles.class).orElseThrow().change(own -> own.withStakePerTrade(Money.eur(Integer.toString(STAKE))).withLossPerTrade(Money.eur("271")));
            amounts.addAll(List.of("7.313", "271 €"));
            JournalDesk journal = desk.context().research().find(JournalDesk.class).orElseThrow();
            await("the journal has its trades", () -> journal.journal().pages().stream().anyMatch(page -> !page.trades().trades().isEmpty()));
            journal.journal().pages().forEach(page -> page.trades().trades().forEach(trade -> names.add(start(trade.instrument().name()))));
            look(desk, "the start page");

            // One window at a time, so that none hides another.
            desk.run(new WorkspaceCommand.ActivatePerspective("market"));
            for (String panel : onFx(() -> desk.workspace().state().panels().stream().map(PanelState::panelId).toList())) desk.run(new WorkspaceCommand.ClosePanel(panel));
            for (PanelKind kind : PanelKind.values()) {
                if (!kind.inMenu() || ResearchPanels.handles(kind) && !ResearchPanels.offered(desk.context(), kind)) continue;
                if (kind.instrumentBound()) for (String about : List.of("Demo Chemie AG", "Demo Call")) {
                    Instrument instrument = held.stream().filter(one -> one.name().equals(about)).findFirst().orElseThrow();
                    look(desk, kind, about, new WorkspaceCommand.OpenInstrumentPanel(kind, instrument, null, null, false));
                }
                else look(desk, kind, "", WorkspaceCommand.OpenPanel.of(kind));
            }
        }
        assertEquals("", String.join("\n", readable));
        assertTrue(covered.size() > 60, "the depot shows itself in many windows: " + covered);
    }

    /** The table of the journal has a column for each of the two sentences the user writes about a trade. */
    @Test void whatTheUserWritesAboutATradeStaysCoveredEvenWhenSecuritiesAreShown() throws Exception {
        try (DemoDesk desk = DemoDesk.start(home, "2026-03-02T11:30:00Z")) {
            JournalDesk journal = desk.context().research().find(JournalDesk.class).orElseThrow();
            await("the journal has its trades", () -> journal.journal().pages().stream().anyMatch(page -> !page.trades().trades().isEmpty()));
            var trade = journal.journal().pages().stream().flatMap(page -> page.trades().trades().stream()).filter(JournalTrade::closed).findFirst().orElseThrow();
            journal.journal().note(trade.id(), note -> note.why("Billig war " + trade.instrument().name()).lesson("Nie wieder nachts kaufen"));
            securities = onFx(() -> new UserSecurities(desk.context(), desk.perspectives()));
            String id = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.JOURNAL));
            desk.run(new WorkspaceCommand.MaximizePanel(id, true));
            TableView<?> table = found("the table", () -> (TableView<?>) desk.stage().getScene().lookup("#journal-trades"));
            onFx(() -> {
                for (TableColumn<?, ?> column : table.getColumns()) column.setVisible(Set.of("name", "result", "why", "lesson").contains(column.getId()));
                return null;
            });
            for (String said : List.of("Billig war", "Nie wieder")) {
                Text text = found(said, () -> table.lookupAll(".text").stream().filter(Text.class::isInstance).map(Text.class::cast)
                        .filter(one -> one.getText().startsWith(said)).findFirst().orElse(null));
                onFx(() -> {
                    Bounds place = text.localToScene(text.getLayoutBounds());
                    WindowPicture picture = WindowPictures.take(desk.stage(), ProblemReports.data(desk.context(), securities)).getFirst();
                    assertTrue(picture.covers().stream().filter(cover -> cover.holds(false)).anyMatch(cover -> cover.area().contains(place.getMinX() + 5, place.getCenterY())), said);
                    return null;
                });
            }
        }
    }

    private static <T> T found(String what, Callable<T> looking) throws Exception {
        await(what, () -> onFx(looking) != null);
        return onFx(looking);
    }

    private static String start(String name) {
        return name.substring(0, Math.min(12, name.length()));
    }

    private static List<AccountPosition> positions(DemoDesk desk) {
        return desk.account().portfolio(TradingFixtures.ACCOUNT).positions();
    }

    /** What the depot is worth, in every way the program may write it. */
    private void remember(AccountPortfolio portfolio) {
        if (portfolio == null) return;
        amount(portfolio.netValue());
        for (AccountPosition position : portfolio.positions()) {
            BigDecimal quantity = position.quantity(), cost = quantity.multiply(position.averageCost());
            if (quantity.compareTo(BigDecimal.valueOf(1000)) > 0) {
                amounts.add(String.format(Locale.GERMANY, "%,.0f", quantity));
                amounts.add(quantity.toPlainString());
            }
            amount(cost);
            amount(position.netValue());
            if (position.netValue() != null) amount(position.netValue().subtract(cost));
        }
    }

    /** A small amount could be the price of something. */
    private void amount(BigDecimal amount) {
        if (amount == null || amount.abs().compareTo(BigDecimal.valueOf(1000)) < 0) return;
        amounts.add(String.format(Locale.GERMANY, "%,.2f", amount.abs()));
        amounts.add(String.format(Locale.GERMANY, "%,.0f", amount.abs()));
    }

    private void look(DemoDesk desk, PanelKind kind, String about, WorkspaceCommand open) throws Exception {
        String id = desk.run(open);
        if (onFx(() -> desk.workspace().state().inCenter(id))) desk.run(new WorkspaceCommand.MaximizePanel(id, true));
        look(desk, about.isEmpty() ? kind.label() : kind.label() + " of " + about);
        desk.run(new WorkspaceCommand.ClosePanel(id));
    }

    private void look(DemoDesk desk, String window) throws Exception {
        // Until nothing new has appeared for a second.
        long until = System.currentTimeMillis() + 60_000;
        for (int before = -1, same = 0; System.currentTimeMillis() < until && same < 5; Thread.sleep(200)) {
            int now = onFx(() -> desk.stage().getScene().getRoot().lookupAll(".text").size());
            same = now == before ? same + 1 : 0;
            before = now;
        }
        onFx(() -> {
            PersonalData data = ProblemReports.data(desk.context(), securities);
            read(desk.stage().getScene().getRoot(), WindowPictures.take(desk.stage(), data).getFirst(), window);
            return null;
        });
    }

    private void read(Node node, WindowPicture picture, String window) {
        if (!node.isVisible() || node.getOpacity() == 0) return;
        String said = node instanceof Text text ? text.getText() : node instanceof TextInputControl field ? field.getText() : null;
        if (said != null && tells(said)) {
            Bounds place = node.localToScene(node.getLayoutBounds());
            double x = place.getCenterX(), y = place.getCenterY();
            if (seen(node, x, y)) {
                boolean hidden = picture.covers().stream().anyMatch(cover -> cover.area().contains(x, y));
                (hidden ? covered : readable).add(window + ": " + said + (hidden ? "" : " in " + way(node)));
            }
        }
        if (node instanceof Parent parent && !(node instanceof TextInputControl)) for (Node child : parent.getChildrenUnmodifiable()) read(child, picture, window);
    }

    private boolean tells(String said) {
        if (names.stream().anyMatch(said::contains)) return true;
        // What a trade costs that is as large as the user allows.
        if (EUROS.matcher(said).results().mapToInt(found -> Integer.parseInt(found.group(1).replace(".", ""))).anyMatch(euros -> euros > STAKE * 0.95 && euros <= STAKE)) return true;
        for (String amount : amounts) {
            if (said.contains(amount) && Pattern.compile("(?<![\\d.,])" + Pattern.quote(amount) + "(?!\\d|[.,]\\d)").matcher(said).find()) return true;
        }
        return false;
    }

    /** Whether nothing cuts this point off or lies on it: a table shows no more than its own area. */
    private static boolean seen(Node node, double x, double y) {
        if (x < 0 || y < 0 || x > node.getScene().getWidth() || y > node.getScene().getHeight()) return false;
        for (Node step = node; step != null; step = step.getParent()) {
            if (step.getClip() != null && !step.localToScene(step.getClip().getBoundsInParent()).contains(x, y)) return false;
            if (step.getStyleClass().contains("notice-card")) return true;
        }
        // A notice lies on everything else.
        return node.getScene().getRoot().lookupAll(".notice-card").stream().noneMatch(card -> card.localToScene(card.getLayoutBounds()).contains(x, y));
    }

    private static String way(Node node) {
        List<String> way = new ArrayList<>();
        for (Node step = node.getParent(); step != null && way.size() < 9; step = step.getParent()) {
            way.add(step.getClass().getSimpleName() + (step.getId() == null ? "" : "#" + step.getId()));
        }
        return String.join(" < ", way);
    }
}
