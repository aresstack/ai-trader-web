package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.WorldScope;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Part;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableMap;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The place and the industry the window is narrowed to, shared with the windows linked with it: what the user chooses here
 * holds there, and what they choose there holds here. What cannot be shown here stays without effect and says why.
 *
 * <p>Asked for one share the window shows the whole world, and leaves the other windows as they are; as soon as it is about
 * all events again it goes by the others again.
 */
final class LinkedScope {
    private final FxWorkspace workspace;
    private final WorldFilters filters;
    private final WorldScope words;
    private final Consumer<MarketScope> missed;
    private final ObservableMap<Part, String> gaps = FXCollections.observableMap(new EnumMap<>(Part.class));
    /** What the linked windows are narrowed to, as far as this one has heard or was told by the user. */
    private MarketScope scope = MarketScope.ALL;
    /** The filters as the others know them. */
    private WorldFilter told = WorldFilter.ALL;
    /** The share the window shows the whole world for, and what of the scope it leaves aside for it. */
    private Company about;
    private final Set<Part> aside = EnumSet.noneOf(Part.class);
    private boolean greeted;
    private int underway;

    /**
     * @param workspace seen from this window; null for a window by itself
     * @param missed    told what the others are narrowed to once everything chosen here has reached them
     */
    LinkedScope(FxWorkspace workspace, WorldFilters filters, WorldScope words, Consumer<MarketScope> missed) {
        this.workspace = workspace;
        this.filters = filters;
        this.words = words;
        this.missed = missed;
    }

    /** What the window cannot use of the scope, each with the reason; for the title. */
    ObservableMap<Part, String> gaps() {
        return gaps;
    }

    // ── Chosen here ─────────────────────────────────────────────

    /** The user has set the filters: the others hear what is new about place and industry. */
    void chosen() {
        if (about != null && !about.equals(filters.asked())) goAlong();
        WorldFilter now = filters.filter();
        if (!now.samePlace(told)) {
            aside.remove(Part.PLACE);
            showPlace(words.place(now.where()));
        }
        if (!Objects.equals(now.choice(), told.choice())) {
            aside.remove(Part.BRANCH);
            showBranch(words.branch(now.choice()));
        }
        told = now;
        explain();
    }

    /** The user wants to see everything, here and in the windows linked with this one. */
    void everything() {
        about = null;
        aside.clear();
        showPlace(null);
        showBranch(null);
        told = filters.filter();
        explain();
    }

    /** The filters were taken off to show the whole world for this share; the others stay narrowed. */
    void showAll(Company share) {
        about = share;
        aside.addAll(EnumSet.allOf(Part.class));
        told = filters.filter();
        explain();
    }

    /** The window is not about the share any more: what it left aside for it holds again. */
    private void goAlong() {
        about = null;
        WorldFilter now = filters.filter();
        // Unless the user has just chosen something else.
        if (aside.contains(Part.PLACE) && now.samePlace(told)) place();
        if (aside.contains(Part.BRANCH) && Objects.equals(now.choice(), told.choice())) industry();
        aside.clear();
        told = filters.filter();
    }

    private void showPlace(MarketScope.Place place) {
        if (Objects.equals(place, scope.place())) return;
        scope = scope.withPlace(place);
        if (workspace != null) tell(workspace.showPlace(place));
    }

    private void showBranch(MarketScope.Branch branch) {
        if (Objects.equals(branch, scope.branch())) return;
        scope = scope.withBranch(branch);
        if (workspace != null) tell(workspace.showBranch(branch));
    }

    /** While a choice is on its way, what is heard may still be the one before; so this window looks once more at the end. */
    private void tell(CompletableFuture<CommandResult> way) {
        underway++;
        way.whenComplete((result, failure) -> Platform.runLater(() -> {
            if (--underway == 0) missed.accept(workspace.scope());
        }));
    }

    // ── Chosen in another window ────────────────────────────────

    /**
     * What the windows linked with this one are narrowed to now, also when it was chosen here.
     *
     * @return whether the filters are others now
     */
    boolean heard(MarketScope next) {
        if (underway > 0) return false;
        MarketScope before = scope;
        boolean first = !greeted;
        greeted = true;
        if (next.equals(before)) return false;
        scope = next;
        WorldFilter shown = filters.filter();
        // Opened for a share, the window does not begin with what the others are narrowed to.
        if (!first || about == null) {
            if (!Objects.equals(before.place(), next.place())) {
                aside.remove(Part.PLACE);
                place();
            }
            if (!Objects.equals(before.branch(), next.branch())) {
                aside.remove(Part.BRANCH);
                industry();
            }
        }
        told = filters.filter();
        explain();
        return !told.equals(shown);
    }

    private void place() {
        filters.place(scope.place() == null ? null : words.place(scope.place()).orElse(null));
    }

    private void industry() {
        filters.industry(scope.branch() == null ? null : words.industry(scope.branch()).orElse(null));
    }

    // ── What stays without effect ───────────────────────────────

    private void explain() {
        Map<Part, String> now = new EnumMap<>(Part.class);
        if (scope.place() != null) {
            if (aside.contains(Part.PLACE)) now.put(Part.PLACE, "Zu " + about.name() + " zeigt das Fenster die Vorgänge der ganzen Welt.");
            else if (words.place(scope.place()).isEmpty()) now.put(Part.PLACE, scope.place().name() + (scope.place().isIndex()
                    ? " steht für kein einzelnes Land." : " gibt es auf der Weltkugel nicht."));
        }
        if (scope.branch() != null) {
            if (aside.contains(Part.BRANCH)) now.put(Part.BRANCH, "Zu " + about.name() + " zeigt das Fenster die Vorgänge aller Branchen.");
            else if (words.industry(scope.branch()).isEmpty()) now.put(Part.BRANCH, "Die Weltkugel führt " + scope.branch().name() + " nicht als Branche.");
        }
        gaps.keySet().retainAll(now.keySet());
        now.forEach((part, reason) -> {
            if (!reason.equals(gaps.get(part))) gaps.put(part, reason);
        });
    }
}
