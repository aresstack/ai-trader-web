package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.scene.Node;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Where a signal is found: at which shares at the moment, when and where in the past, or when the share the user looks at
 * gave it. The heading says which of the three is listed and is the drop-down that changes it.
 */
final class SignalFinds extends VBox {
    /** What can be listed. */
    enum Kind {
        NOW, PAST, SHARE
    }

    private static final String KEPT = "hit-rates-list";

    /**
     * What the lists are about.
     *
     * @param now        where a share has to be for the signal it shows at the moment to count
     * @param recent     how many trading days back a signal still counts as shown now
     * @param record     the situation of the record on screen, whose cases are listed
     * @param days       trading days a share would have been held
     * @param measuredAt when the figures were put together
     * @param share      the one the user looks at; null without one
     * @param own        the situation in which the cases of this share are of interest
     */
    record About(EvidenceSubject signal, Situation now, int recent, Situation record, int days, Instant measuredAt, Instrument share, Situation own) {
    }

    private final Evidence evidence;
    private final ViewMemory.Window memory;
    private final SignalShares shares;
    private final SignalCases cases;
    private final ChoiceMenu<Kind> title = new ChoiceMenu<>("Aktien, die das Signal gerade zeigen, oder frühere Fälle");
    private Kind kind;
    private About about;

    SignalFinds(Evidence evidence, ViewMemory.Window memory, SignalShares shares, SignalCases cases) {
        super(4);
        this.evidence = evidence;
        this.memory = memory;
        this.shares = shares;
        this.cases = cases;
        kind = memory.get(KEPT).flatMap(name -> Arrays.stream(Kind.values()).filter(one -> one.name().equals(name)).findFirst()).orElse(Kind.NOW);
        getStyleClass().add("signal-finds");
        title.setId("signal-shares-title");
        title.getStyleClass().add("heading");
        title.setAccessibleText("Welche Fälle");
        title.setMinWidth(0);
        title.setLongest(44);
        title.add(Kind.NOW, "Gerade bei keiner Aktie").add(Kind.PAST, "Frühere Fälle");
        title.setOnChosen(chosen -> {
            kind = chosen;
            memory.put(KEPT, chosen.name());
            show(about);
        });
        VBox.setVgrow(shares, Priority.ALWAYS);
        VBox.setVgrow(cases, Priority.ALWAYS);
        getChildren().addAll(title, shares, cases);
        seen(shares, true);
        seen(cases, false);
    }

    private static void seen(Node list, boolean shown) {
        list.setVisible(shown);
        list.setManaged(shown);
    }

    void show(About next) {
        about = next;
        if (next == null) return;
        Instrument share = next.share();
        List<SignalDay> now = evidence.showing(next.signal().id(), next.now(), next.recent());
        title.setAvailable(Kind.NOW, true, now.isEmpty() ? "Gerade bei keiner Aktie" : now.size() == 1 ? "Gerade bei einer Aktie" : "Gerade bei " + EvidenceText.number(now.size()) + " Aktien", "");
        title.entries(share == null ? List.of() : List.of(new ChoiceMenu.Entry<>(Kind.SHARE, "Frühere Fälle bei " + share.name(), "", "")));
        // After a start the linked windows say a moment later what the user looks at.
        Kind shown = kind == Kind.SHARE && share == null ? Kind.PAST : kind;
        title.setWanted(shown);
        title.setTooltip(MeasureState.tip(switch (shown) {
            case NOW -> "Gezeigt " + SignalShares.within(next.recent()) + ", " + next.now().text() + ".";
            case PAST -> "Wann das Signal kam und was danach aus dem Kurs wurde, " + next.record().text() + ". Einzelne Fälle sind Beispiele und kein Beweis.";
            case SHARE -> "Wann " + share.name() + (next.own().days().isEmpty() ? "" : " " + next.own().days()) + " das Signal zeigte und was danach aus dem Kurs wurde.";
        }));
        seen(shares, shown == Kind.NOW);
        seen(cases, shown != Kind.NOW);
        switch (shown) {
            case NOW -> shares.show(next.signal().id(), next.now(), now);
            case PAST -> cases.show(new SignalCases.Wish(next.signal(), next.record(), "", "", next.days(), next.measuredAt()));
            case SHARE -> cases.show(new SignalCases.Wish(next.signal(), next.own(), share.isin(), share.name(), next.days(), next.measuredAt()));
        }
    }

    /** The prices of the shares are of another day now. */
    void forget() {
        shares.forget();
    }

    /** Stops reading. */
    void close() {
        shares.close();
        cases.close();
    }
}
