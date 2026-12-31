package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarScope;
import com.aresstack.aitrader.application.events.CalendarScope.Option;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Part;
import com.aresstack.aitrader.domain.MarketScope.Place;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.IndustryIcons;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableMap;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The country and the line of business the calendar is narrowed to, shared with the windows linked with it: what the user
 * chooses here holds there, and what they choose there holds here. Two lists at the end of the selection to choose from,
 * and for the title the reason where a choice has no effect on the dates.
 */
final class EventScope {
    private static final String COUNTRY = "Land", INDUSTRY = "Branche", EVERYWHERE = "Alle Länder", EVERYTHING = "Alle Branchen";
    private static final int ICON = 14;

    /**
     * Which dates belong to what is chosen; made on a worker.
     *
     * @param selection what is shown of them; while none of the own values belongs to the choice, what matters to everybody
     * @param owned     whether one of the own values belongs to it
     * @param scope     what of the choice holds for these dates
     * @param gaps      why the rest has no effect
     * @param within    the dates that belong to it
     */
    record Narrowed(CalendarSelection selection, boolean owned, MarketScope scope, Map<Part, String> gaps, List<CalendarItem> within) {
        /** @param wish what the user wants to see, also while there is nothing of it */
        static Narrowed of(CalendarScope home, MarketScope chosen, CalendarSelection wish, Collection<OwnValue> own, List<CalendarItem> dates) {
            boolean owned = home.owns(chosen, own);
            CalendarSelection shown = wish == CalendarSelection.MINE && (own.isEmpty() || !owned) ? CalendarSelection.IMPORTANT : wish;
            Map<Part, String> gaps = home.gaps(chosen, shown);
            MarketScope scope = CalendarScope.without(chosen, gaps);
            return new Narrowed(shown, owned, scope, gaps, home.narrow(dates, scope));
        }
    }

    /**
     * What there is to choose, each with how many of the shown days' dates it has: a country within the chosen line of
     * business, a line of business within the chosen country. Made on a worker.
     */
    record Offer(MarketScope chosen, CalendarSelection selection, List<Option<Place>> places, List<Option<Branch>> branches) {
        static Offer of(CalendarScope home, MarketScope chosen, Narrowed narrowed, List<CalendarItem> dates) {
            Predicate<CalendarItem> shown = narrowed.selection()::shows;
            MarketScope scope = narrowed.scope();
            return new Offer(chosen, narrowed.selection(), home.places(dates, shown.and(home.within(MarketScope.ALL.withBranch(scope.branch())))),
                    home.branches(dates, shown.and(home.within(MarketScope.ALL.withPlace(scope.place())))));
        }

        /** The countries worth a line. Whoever looks at the own values wants to see from here what else happens in a country. */
        List<Option<Place>> others() {
            return places.stream().skip(CalendarScope.ALWAYS).filter(place -> place.dates() > 0 || selection == CalendarSelection.MINE).toList();
        }
    }

    private final FxWorkspace workspace;
    private final ChoiceMenu<CalendarSelection> menu;
    private final Runnable changed;
    private final ObservableMap<Part, String> gaps = FXCollections.observableMap(new EnumMap<>(Part.class));
    private MarketScope chosen;
    private Offer offer;
    /** The last choice was made in this window, and nobody has seen yet what came of it. */
    private boolean here;
    private int underway;

    /**
     * @param workspace seen from this window; null for a window by itself
     * @param menu      the drop-down the two lists stand in
     * @param changed   called when another place or line of business is chosen, wherever that was
     */
    EventScope(FxWorkspace workspace, ChoiceMenu<CalendarSelection> menu, Runnable changed) {
        this.workspace = workspace;
        this.menu = menu;
        this.changed = changed;
        chosen = workspace == null ? MarketScope.ALL : workspace.scope();
    }

    /** What the windows are narrowed to, also what has no effect here. */
    MarketScope chosen() {
        return chosen;
    }

    /** What the dates cannot be narrowed to as things stand, each with the reason; for the title. */
    ObservableMap<Part, String> gaps() {
        return gaps;
    }

    /** Whether a choice is on its way to the linked windows; it holds here once it comes back. */
    boolean underway() {
        return underway > 0;
    }

    // --- Choosing ------------------------------------------------------------------------------

    /** What the windows are narrowed to now, also when it was chosen here. */
    void heard(MarketScope scope) {
        if (scope.equals(chosen)) return;
        chosen = scope;
        changed.run();
    }

    private void choose(Place place) {
        choose(chosen.withPlace(place), all -> all.showPlace(place));
    }

    private void choose(Branch branch) {
        choose(chosen.withBranch(branch), all -> all.showBranch(branch));
    }

    /** Shows everything again, here and in the linked windows. */
    void everything() {
        if (chosen.place() != null) choose((Place) null);
        if (chosen.branch() != null) choose((Branch) null);
    }

    private void choose(MarketScope next, Function<FxWorkspace, CompletableFuture<CommandResult>> way) {
        // The same once more changes nothing, and what another window chooses next was not chosen here.
        here = !next.equals(chosen);
        if (workspace == null) {
            heard(next);
            return;
        }
        underway++;
        way.apply(workspace).whenComplete((result, failure) -> Platform.runLater(() -> {
            underway--;
            heard(workspace.scope());
        }));
    }

    /** Whether what is shown now was chosen in this window; says so once. */
    boolean chosenHere() {
        boolean own = here;
        here = false;
        return own;
    }

    // --- Showing -------------------------------------------------------------------------------

    void show(Narrowed narrowed) {
        gaps.keySet().retainAll(narrowed.gaps().keySet());
        narrowed.gaps().forEach((part, reason) -> {
            if (!reason.equals(gaps.get(part))) gaps.put(part, reason);
        });
    }

    /** An open list keeps what it offers until it is closed, see {@link ChoiceMenu#commands}. */
    void show(Offer now) {
        if (now.equals(offer)) return;
        offer = now;
        Place place = now.chosen().place();
        Branch branch = now.chosen().branch();
        menu.commands(List.of(places(now, place), branches(now, branch)));
    }

    private Menu places(Offer now, Place place) {
        List<Option<Place>> always = now.places().stream().limit(CalendarScope.ALWAYS).toList(), others = now.others();
        Menu places = list(COUNTRY, place == null ? "" : place.name());
        places.getItems().add(item(EVERYWHERE, 0, place == null, () -> choose((Place) null)));
        // Another window may have been narrowed to an index, a part of the world or a country without a date in these days.
        if (place != null && Stream.concat(always.stream(), others.stream()).noneMatch(option -> same(option.value(), place))) {
            places.getItems().add(item(place.name(), 0, true, () -> choose(place)));
        }
        for (List<Option<Place>> part : List.of(always, others)) {
            if (part.isEmpty()) continue;
            places.getItems().add(new SeparatorMenuItem());
            part.forEach(option -> places.getItems().add(item(option.name(), option.dates(), place != null && same(option.value(), place), () -> choose(option.value()))));
        }
        return places;
    }

    private Menu branches(Offer now, Branch branch) {
        Menu branches = list(INDUSTRY, branch == null ? "" : branch.name());
        String general = CalendarScope.general(now.selection());
        if (!general.isEmpty()) {
            branches.setDisable(true);
            MenuTips.tip(branches, general);
        }
        branches.getItems().add(item(EVERYTHING, 0, branch == null, () -> choose((Branch) null)));
        // Another window or an advisor may have asked for something finer or wider than what stands here.
        if (branch != null && now.branches().stream().noneMatch(option -> same(option.value(), branch))) {
            branches.getItems().add(item(branch.name(), 0, true, () -> choose(branch)));
        }
        branches.getItems().add(new SeparatorMenuItem());
        for (Option<Branch> option : now.branches()) {
            MenuItem item = item(option.name(), option.dates(), branch != null && same(option.value(), branch), () -> choose(option.value()));
            icon(option.name()).ifPresent(path -> item.setGraphic(Icons.of(path, ICON)));
            branches.getItems().add(item);
        }
        return branches;
    }

    private static Optional<String> icon(String branch) {
        return IndustryGroups.bundled().all().stream().filter(group -> group.label().equals(branch)).findFirst().map(IndustryIcons::of);
    }

    /** @param value what is chosen in it; empty for everything */
    private static Menu list(String name, String value) {
        // Two spaces end the name, so an advisor finds the list by its name alone.
        Menu list = new Menu(value.isEmpty() ? name : name + "  ·  " + value);
        list.setMnemonicParsing(false);
        return list;
    }

    private static MenuItem item(String name, int dates, boolean chosen, Runnable choose) {
        RadioMenuItem item = new RadioMenuItem(dates == 0 ? name : name + "  ·  " + dates);
        item.setMnemonicParsing(false);
        item.setSelected(chosen);
        item.setOnAction(event -> {
            // It shows what holds, and that is the former choice until the windows have heard of the new one.
            item.setSelected(chosen);
            choose.run();
        });
        return item;
    }

    /** One window's "Europa" may count a country more than another's. */
    private static boolean same(Place one, Place other) {
        return one.equals(other) || !one.isIndex() && !other.isIndex() && (one.name().equals(other.name()) || one.countries().equals(other.countries()));
    }

    private static boolean same(Branch one, Branch other) {
        return one.equals(other) || one.name().equals(other.name());
    }

    // --- For the advisors ----------------------------------------------------------------------

    /** The two lists as settings of the window; empty until there is something to choose. */
    List<Presentable.Choice> choices() {
        if (offer == null) return List.of();
        String general = CalendarScope.general(offer.selection());
        return List.of(choice(COUNTRY, chosen.place() == null ? EVERYWHERE : chosen.place().name(), EVERYWHERE, offer.places(), this::choose),
                choice(INDUSTRY, chosen.branch() == null ? EVERYTHING : chosen.branch().name(), EVERYTHING, offer.branches(), branch -> {
                    // The user finds the list greyed out; what was chosen before can be taken back all the same.
                    if (branch != null && !general.isEmpty()) throw new IllegalArgumentException(general + " Wähle zuerst unter „Welche Termine“ etwas anderes.");
                    choose(branch);
                }));
    }

    private static <T> Presentable.Choice choice(String name, String value, String all, List<Option<T>> options, Consumer<T> choose) {
        List<String> names = Stream.concat(Stream.of(all), options.stream().map(Option::name)).toList();
        return new Presentable.Choice(name, value, names,
                wanted -> choose.accept(options.stream().filter(option -> option.name().equals(wanted)).map(Option::value).findFirst().orElse(null)),
                "Welche Termine > " + name);
    }
}
