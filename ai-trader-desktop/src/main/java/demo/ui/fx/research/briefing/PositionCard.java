package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.trading.position.PositionWatch;
import com.aresstack.aitrader.application.trading.position.RelatedPositions;
import com.aresstack.aitrader.application.trading.position.RelatedPositions.Held;
import com.aresstack.aitrader.application.trading.position.RelatedPositions.Line;
import com.aresstack.aitrader.application.trading.position.RelatedPositions.Relation;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.trading.TradingActions;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * What the user has to do with this security: pieces of it, the share behind it and products on the same share, in the
 * depot and in the practice accounts, and the alarms set on it. Real money and play money each keep their own line.
 */
final class PositionCard extends Card {
    private static final int ROWS = 4;

    private final Label worth = Bits.whole("", "second"), gain = Bits.move(null);
    private final HBox value = Bits.line(8, worth, gain);
    private final Tooltip course = Bits.tooltip("");
    private final VBox others = new VBox(3);
    private final Label more = Bits.text("", "small");
    private final VBox alarms = new VBox(3);
    private final ChangeListener<AccountId> chosen = (property, before, now) -> again();
    private final List<Subscription> heard = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private InstrumentRef about;
    private Subscription following;
    /** Null until the accounts have answered. */
    private RelatedPositions held;
    private OwnPosition main;
    private List<Line> shownLines = List.of();
    private List<String> shownAlarms = List.of();
    private StockBriefing briefing;

    PositionCard(PageActions page) {
        super(BriefingCard.POSITION, page);
        content(Bits.click(value, () -> open(main)), others, Bits.click(more, () -> open(null)), alarms);
        Confidential.mark(this);
        details(PanelKind.POSITIONS, "Positionsüberwachung öffnen");
        if (accounts() != null) accounts().selectedProperty().addListener(chosen);
        page.desk().context().research().find(AlertDesk.class).ifPresent(desk -> heard.add(desk.onChange(() -> Platform.runLater(this::again))));
    }

    private AccountOverviewController accounts() {
        return page().desk().context().accountOverview();
    }

    private AccountId account() {
        return accounts() == null ? null : accounts().selectedProperty().get();
    }

    private void again() {
        if (briefing != null) show(briefing);
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[0];
    }

    @Override double usualHeight() {
        return 92;
    }

    @Override boolean waiting() {
        return following != null && held == null;
    }

    /** The accounts answer in the background; what is known of the security stays until they do. */
    private void follow(Instrument instrument) {
        InstrumentRef next = InstrumentRef.of(instrument);
        if (next.equals(about)) return;
        if (about == null || !next.sameInstrument(about)) held = null;
        about = next;
        if (following != null) following.close();
        following = page().desk().context().research().find(PositionWatch.class).map(positions -> positions.follow(instrument, now -> Platform.runLater(() -> {
            if (!next.equals(about)) return;
            held = now;
            again();
        }))).orElse(null);
    }

    @Override Answer fill(StockBriefing next) {
        briefing = next;
        Instrument instrument = next.subject().instrument();
        follow(instrument);
        alarms(page().desk().context().research().find(AlertDesk.class).map(desk -> desk.alerts(instrument).stream().map(alert -> alert.text()).toList()).orElse(List.of()));
        AccountId account = account();
        main = held == null ? null : held.ordered(account).stream().findFirst().filter(first -> first.relation() == Relation.ITSELF).map(Held::position).orElse(null);
        // How a warrant of the chosen account stands is told by the card about it.
        boolean told = next.subject().form() == SecurityForm.DERIVATIVE && main != null
                && (main.practising() ? main.practice().equals(account) : !PracticeAccounts.isPractice(account));
        show(value, main != null && !told && main.value() != null);
        if (value.isVisible()) {
            worth.setText("Wert " + BriefingText.price(main.value(), main.currency()));
            Bits.move(gain, main.percent());
            show(gain, main.percent() != null);
            tell(value, course, course(main));
        }
        lines(held == null ? List.of() : held.lines(account));
        if (held == null) return Answer.none("", "");
        String sentence = held.sentence(account);
        if (!sentence.isEmpty()) return Answer.of(sentence, main == null ? "" : course(main));
        String elsewhere = held.depot() ? practises() ? "Weder im Depot noch im Übungskonto." : "" : practises() ? depot() : "";
        return shownAlarms.isEmpty() ? Answer.none(nothing() + ", kein Alarm", elsewhere) : Answer.of(nothing(), elsewhere);
    }

    private boolean practises() {
        return accounts() != null && accounts().practice().isPresent();
    }

    /** That nothing is held is said of the accounts that were read, and of no other. */
    private String nothing() {
        if (held.depot()) return briefing.subject().form() == SecurityForm.INDEX ? "Du hast keinen Schein darauf" : "Du hast nichts davon";
        return practises() ? "Nichts im Übungskonto" : "Dein Depot ist noch nicht gelesen";
    }

    private String depot() {
        return Offline.is(page().desk().context().connection()) ? "Dein Depot ist erst nach der Anmeldung zu sehen." : "Dein Depot wird noch gelesen.";
    }

    /** What a position has cost and brought, e.g. "Gekauft im Schnitt zu 12,40 €", "Gewinn seit dem Kauf: 402,10 €". */
    private static String course(OwnPosition position) {
        List<String> lines = new ArrayList<>();
        if (position.cost() != null) lines.add("Gekauft im Schnitt zu " + BriefingText.price(position.cost(), position.currency()));
        if (position.result() != null) {
            lines.add((position.result().signum() < 0 ? "Verlust" : "Gewinn") + " seit dem Kauf: " + BriefingText.price(position.result().abs(), position.currency()));
        }
        return String.join("\n", lines);
    }

    /** An empty tooltip would be an empty box. */
    private static void tell(Node node, Tooltip tooltip, String text) {
        tooltip.setText(text);
        if (text.isEmpty()) Tooltip.uninstall(node, tooltip);
        else Tooltip.install(node, tooltip);
    }

    /** The list of the positions, at this one; null for all of them. */
    private void open(OwnPosition position) {
        TradingActions.position(page().desk().context(), position == null ? null : position.key()).run();
    }

    // ── What else is held ─────────────────────────────────────

    /** One position: what it is and how much of it, and how it stands since the purchase. */
    private final class Row extends HBox {
        private final Label title = Bits.text(""), detail = Bits.text("", "small"), gain = Bits.move(null);
        private final Tooltip tip = Bits.tooltip("");
        private Held shown;

        Row() {
            super(6);
            setAlignment(Pos.CENTER_LEFT);
            title.setMinWidth(0);
            detail.setMinWidth(0);
            getChildren().addAll(Bits.symbol(Icons.WALLET), Bits.wide(new VBox(title, detail)), gain);
            Bits.click(this, () -> {
                // The same security in another account is on this page already; how it stands there is told in the list.
                if (shown.relation() == Relation.ITSELF) open(shown.position());
                else page().go(shown.position().instrument().id());
            });
        }

        void show(Line line) {
            shown = line.held();
            title.setText(line.title());
            detail.setText(line.detail());
            Bits.move(gain, shown.position().percent());
            List<String> about = new ArrayList<>();
            if (shown.link().product()) about.add(ProductText.describe(shown.link()));
            if (shown.position().value() != null) about.add("Wert " + BriefingText.price(shown.position().value(), shown.position().currency()));
            String course = course(shown.position());
            if (!course.isEmpty()) about.add(course);
            tell(this, tip, String.join("\n", about));
        }
    }

    private void lines(List<Line> next) {
        shownLines = next;
        int count = Math.min(next.size(), ROWS);
        while (rows.size() < count) rows.add(new Row());
        for (int k = 0; k < count; k++) rows.get(k).show(next.get(k));
        if (others.getChildren().size() != count) others.getChildren().setAll(rows.subList(0, count));
        show(others, count > 0);
        show(more, next.size() > count);
        int rest = next.size() - count;
        more.setText(rest == 1 ? "und eine weitere Position" : "und " + rest + " weitere Positionen");
    }

    private void alarms(List<String> set) {
        if (!set.equals(shownAlarms)) {
            shownAlarms = List.copyOf(set);
            alarms.getChildren().setAll(set.stream().limit(ROWS).map(text -> Bits.line(6, Bits.symbol(Icons.BELL), Bits.wide(Bits.wrapped(text)))).toList());
        }
        show(alarms, !set.isEmpty());
    }

    @Override String text() {
        List<String> lines = new ArrayList<>(List.of(super.text()));
        if (value.isVisible()) lines.add(worth.getText() + (gain.isVisible() ? ", " + gain.getText() + " seit dem Kauf" : ""));
        shownLines.forEach(line -> lines.add(line.title() + ", " + line.detail() + (line.held().position().percent() == null ? "" : ", " + BriefingText.signed(line.held().position().percent()) + " seit dem Kauf")));
        shownAlarms.forEach(alarm -> lines.add("Alarm: " + alarm));
        return String.join("\n", lines);
    }

    @Override void close() {
        super.close();
        heard.forEach(Subscription::close);
        if (following != null) following.close();
        following = null;
        about = null;
        if (accounts() != null) accounts().selectedProperty().removeListener(chosen);
    }
}
