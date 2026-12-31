package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.timesales.TradeFilter;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.WatchlistPlace;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * UI-independent user intentions. JavaFX, the integrated assistant and MCP issue the same
 * commands. There is intentionally no command that places, changes or cancels an order.
 *
 * <p>Workspace commands address the active perspective unless {@code perspectiveId} says otherwise, or the window they
 * are about belongs to another one, see {@link OfWindow}.
 */
public sealed interface WorkspaceCommand {
    /**
     * A command of a window, or about it. One that stands beside the main window stays on screen when the user turns to
     * another perspective, and what happens in it holds in its own.
     */
    sealed interface OfWindow extends WorkspaceCommand {
        String panelId();
    }

    /**
     * Select an instrument for a group; either a resolved instrument or a provider id. A pick in a window with a
     * list names the main group and the window ({@link #from}): it goes where the window's link leads, to everybody,
     * to its colour or, from an unlinked one, nowhere else.
     */
    record SelectInstrument(String group, Instrument instrument, Listing listing, String instrumentId,
                            String sourcePanelId) implements WorkspaceCommand {
        public SelectInstrument {
            group = group == null ? WorkspaceState.DEFAULT_GROUP : group;
            if (instrument == null && (instrumentId == null || instrumentId.isBlank())) {
                throw new IllegalArgumentException("Instrument or instrument id is required.");
            }
        }

        public static SelectInstrument of(String group, Instrument instrument) {
            return new SelectInstrument(group, instrument, null, null, null);
        }

        public static SelectInstrument of(String group, Instrument instrument, Listing listing) {
            return new SelectInstrument(group, instrument, listing, null, null);
        }

        public static SelectInstrument byId(String group, String instrumentId) {
            return new SelectInstrument(group, null, null, instrumentId, null);
        }

        public SelectInstrument from(String panelId) {
            return new SelectInstrument(group, instrument, listing, instrumentId, panelId);
        }
    }

    /**
     * The user passes a row of a list on, with a double click or Enter: every window that goes by the list shows it. A
     * list with a plain chain speaks to everybody, the order ticket included, one with a colour to the windows of that
     * colour, and an unlinked one to none; its pick opens in a chart of its own. The answer refers to the chart that
     * shows the pick. Marking a row, with one click or the arrow keys, is no command.
     *
     * @param panelId the window with the list; null for a pick made outside of any
     */
    record PickInstrument(String panelId, Instrument instrument, Listing listing, String instrumentId, Chart chart) implements OfWindow {
        /** What a pick does about the chart that goes by the list. */
        public enum Chart {
            /** Nothing: whoever picks opens another window for it. */
            NONE,
            /** The pick is there to be seen: a chart opens where none goes by the list, and it comes forward where all windows that do are hidden. */
            THERE,
            /** The user asked for the chart, so it comes to the front. */
            IN_FRONT
        }

        public PickInstrument {
            chart = chart == null ? Chart.THERE : chart;
            if (instrument == null && (instrumentId == null || instrumentId.isBlank())) {
                throw new IllegalArgumentException("Instrument or instrument id is required.");
            }
        }

        public static PickInstrument of(String panelId, Instrument instrument, Listing listing) {
            return new PickInstrument(panelId, instrument, listing, null, Chart.THERE);
        }

        public static PickInstrument byId(String panelId, String instrumentId) {
            return new PickInstrument(panelId, null, null, instrumentId, Chart.THERE);
        }

        public PickInstrument with(Chart value) {
            return new PickInstrument(panelId, instrument, listing, instrumentId, value);
        }
    }

    /**
     * Narrow lists to a place: in the window the user chose it in and in all windows linked with it, as far as they
     * can be narrowed so ({@link PanelKind#narrowedBy()}). No window changes its instrument.
     *
     * @param panelId the window; null for a choice made outside of any window, which holds for the plainly linked ones
     * @param place   null for the whole world
     */
    record ShowPlace(String panelId, MarketScope.Place place) implements OfWindow { }

    /**
     * The same for a line of business.
     *
     * @param branch null for all of them
     */
    record ShowBranch(String panelId, MarketScope.Branch branch) implements OfWindow { }

    /** Change the listing of the group's current instrument. */
    record SelectListing(String group, Listing listing, String listingId, String sourcePanelId)
            implements WorkspaceCommand {
        public SelectListing {
            group = group == null ? WorkspaceState.DEFAULT_GROUP : group;
            if (listing == null && (listingId == null || listingId.isBlank())) {
                throw new IllegalArgumentException("Listing or listing id is required.");
            }
        }
    }

    record OpenPanel(PanelKind kind, String group, PanelSettings settings, boolean focusExisting)
            implements WorkspaceCommand {
        public OpenPanel {
            Objects.requireNonNull(kind, "kind");
            // An entry such as "Analysten" opens the window it is a tab of.
            if (kind != kind.window()) {
                settings = settings == null ? PanelSettings.defaultsFor(kind) : settings;
                kind = kind.window();
            }
        }

        public static OpenPanel of(PanelKind kind) {
            return new OpenPanel(kind, WorkspaceState.DEFAULT_GROUP, null, true);
        }

        /**
         * What somebody means who names a window in the menu, in the search or with its keys: the one that is open,
         * and where a window shows an instrument, the one that follows the focus; without one it opens. A chart is
         * always a further one.
         */
        public static OpenPanel named(PanelKind kind) {
            if (kind == PanelKind.CHART) return fresh(kind);
            return kind.instrumentBound() ? new OpenPanel(kind, WorkspaceState.FOCUS_GROUP, null, true) : of(kind);
        }

        /**
         * A further window, whichever ones are open. One that shows an instrument follows the window with the
         * focus until the user names an instrument in it or drops one onto it.
         */
        public static OpenPanel fresh(PanelKind kind) {
            return new OpenPanel(kind, null, null, false);
        }
    }

    /**
     * Give one panel an instrument, e.g. after a drag-and-drop or a choice in its own search. A window that
     * followed the one with the focus is unlinked by it; a window with a colour changes the whole colour.
     */
    record AssignInstrument(String panelId, Instrument instrument, Listing listing, String instrumentId)
            implements OfWindow {
        public AssignInstrument {
            Objects.requireNonNull(panelId, "panelId");
            if (instrument == null && (instrumentId == null || instrumentId.isBlank())) {
                throw new IllegalArgumentException("Instrument or instrument id is required.");
            }
            if (listing != null && instrument != null && !listing.instrumentId().equals(instrument.id())) {
                throw new IllegalArgumentException("Listing does not belong to the instrument.");
            }
        }

        public static AssignInstrument of(String panelId, Instrument instrument, Listing listing) {
            return new AssignInstrument(panelId, instrument, listing, null);
        }
    }

    /**
     * A window turns to an instrument without the user naming it there: the order ticket back to an order begun, the
     * trade plan to a plan opened from its menu, the strategies to the share of a menu elsewhere. Its chain stays as it
     * is: a window that goes along with the others takes them with it, as a pick in a list does, one with a colour takes
     * that colour along, and an unlinked one changes the instrument of its own.
     *
     * @param panelId the window; null outside of any, which speaks to the plainly linked ones
     */
    record TurnToInstrument(String panelId, Instrument instrument, Listing listing) implements OfWindow {
        public TurnToInstrument {
            Objects.requireNonNull(instrument, "instrument");
        }
    }

    /**
     * Open a new, independent window of an instrument-bound kind showing the given instrument
     * and, when known, listing; e.g. a double-click on a watchlist entry or a venue row.
     *
     * @param venueChosen the user asked for this very venue; otherwise a chart takes the one that suits charts
     */
    record OpenInstrumentPanel(PanelKind kind, Instrument instrument, Listing listing, String instrumentId, boolean venueChosen)
            implements WorkspaceCommand {
        public OpenInstrumentPanel {
            Objects.requireNonNull(kind, "kind");
            if (instrument == null && (instrumentId == null || instrumentId.isBlank())) {
                throw new IllegalArgumentException("Instrument or instrument id is required.");
            }
            if (listing != null && instrument != null && !listing.instrumentId().equals(instrument.id())) {
                throw new IllegalArgumentException("Listing does not belong to the instrument.");
            }
        }

        public OpenInstrumentPanel(PanelKind kind, Instrument instrument, Listing listing, String instrumentId) {
            this(kind, instrument, listing, instrumentId, false);
        }

        public static OpenInstrumentPanel of(PanelKind kind, Instrument instrument, Listing listing) {
            return new OpenInstrumentPanel(kind, instrument, listing, null);
        }

        /** At exactly the venue the user pointed at. */
        public static OpenInstrumentPanel at(PanelKind kind, Instrument instrument, Listing venue) {
            return new OpenInstrumentPanel(kind, instrument, venue, null, true);
        }
    }

    /** @param forgotten no step the user could take back, for a window that only stood there to show something, as in a lesson */
    record ClosePanel(String panelId, boolean forgotten) implements OfWindow {
        public ClosePanel(String panelId) {
            this(panelId, false);
        }
    }

    record UndockPanel(String panelId, boolean undocked) implements OfWindow { }

    /** Remember where on the screens a window stands that was taken out of the main window. */
    record PlaceOutside(String panelId, WindowPlacement place) implements OfWindow {
        public PlaceOutside {
            Objects.requireNonNull(place, "place");
        }
    }

    /**
     * The central area of a perspective is on screen in this size. Windows that have no place yet get one
     * now, and a window opened later knows the area it has to fit into.
     *
     * @param gap     free pixels around windows whose place is chosen for the user
     * @param settled the size came to rest; places from older files, in pixels of an area nobody recorded,
     *                are taken as places in this one, so that these windows follow its size from now on
     */
    record PlaceWindows(String perspectiveId, double areaWidth, double areaHeight, double gap, boolean settled) implements WorkspaceCommand {
        public PlaceWindows {
            Objects.requireNonNull(perspectiveId, "perspectiveId");
            if (!(areaWidth > 0) || !(areaHeight > 0)) throw new IllegalArgumentException("Area size must be positive.");
            gap = Math.max(0, gap);
        }
    }

    /** Put all open windows of the central area in order; the window used last becomes the main one. */
    record ArrangeWindows(WindowPlaces.Arrangement arrangement) implements WorkspaceCommand {
        public ArrangeWindows {
            Objects.requireNonNull(arrangement, "arrangement");
        }
    }

    /**
     * Snap a central window into a zone of the central area: the zone's share of the area,
     * minus the gap on every side (a setting, 0 by default so neighbours touch like windows in
     * FancyZones without spacing), becomes the window's geometry; a maximized window is restored first.
     */
    record SnapPanel(String panelId, SnapZone zone, double areaWidth, double areaHeight, double gap) implements OfWindow {
        public static final double DEFAULT_GAP = 0;

        public SnapPanel {
            Objects.requireNonNull(panelId, "panelId");
            Objects.requireNonNull(zone, "zone");
            if (areaWidth <= 0 || areaHeight <= 0) throw new IllegalArgumentException("Area size must be positive.");
            if (gap < 0) throw new IllegalArgumentException("Gap must not be negative.");
        }

        public SnapPanel(String panelId, SnapZone zone, double areaWidth, double areaHeight) {
            this(panelId, zone, areaWidth, areaHeight, DEFAULT_GAP);
        }

        public PanelBounds bounds() {
            return zone.bounds(areaWidth, areaHeight, gap);
        }
    }

    /** Remember where the user placed a panel window. */
    record MovePanel(String panelId, PanelBounds bounds) implements OfWindow {
        public MovePanel {
            Objects.requireNonNull(bounds, "bounds");
        }
    }

    record MaximizePanel(String panelId, boolean maximized) implements OfWindow { }

    /**
     * Park a central window in the status bar, or restore it. The panel instance, its bounds and
     * its maximized state stay untouched, so the restore returns to exactly the previous frame.
     * Only windows in the central area can be minimized; slot panels are hidden instead.
     */
    record MinimizePanel(String panelId, boolean minimized) implements OfWindow { }

    /**
     * Link a window to the one with the focus ({@link WorkspaceState#FOCUS_GROUP}), to a colour
     * ({@link ColourGroup#id()}), or to none. The first window of a colour gives it its instrument, the
     * others take the colour's. A window that leads the linked ones and is linked itself keeps its instrument, and
     * so do they, until the user turns to another window or picks an instrument. Without a link
     * ({@code group == null}) the window goes back to the last instrument of its own; one that never had any keeps
     * what it shows. The window stays where it is.
     * The place and the line of business a list is narrowed to go the same way, but an unlinked list always
     * keeps the ones it shows.
     *
     * <p>For a window with tabs it is the link of the tab in front; such a window remembers no instrument beside the one
     * it shows and keeps that one.
     *
     * @param keepShown unlinking keeps the instrument shown now, also when the window remembers one of its own
     */
    record LinkPanel(String panelId, String group, boolean keepShown) implements OfWindow {
        public LinkPanel(String panelId, String group) {
            this(panelId, group, false);
        }
    }

    /**
     * A new tab in a window that has tabs ({@link PanelKind#tabbed}), to the right of the others; it comes to the front. It
     * is linked with the other windows and shows what they show; one that is opened for an instrument has it as its own
     * and is unlinked. Its id is the result's reference.
     *
     * @param instrument what it starts with; null for what the linked windows show
     * @param listing    the venue the instrument comes with; null for the usual one
     */
    record OpenTab(String panelId, Instrument instrument, Listing listing) implements OfWindow {
        public OpenTab(String panelId) {
            this(panelId, null, null);
        }
    }

    /** Bring a tab to the front of its window. The window then shows its instrument and has its link; the tab behind keeps its own. */
    record ShowTab(String panelId, String tabId) implements OfWindow { }

    /** Close a tab. In place of the one in front comes its neighbour; the only one of a window stays. */
    record CloseTab(String panelId, String tabId) implements OfWindow { }

    /**
     * Link a tab, which need not be in front, like {@link LinkPanel} does it with a window. An unlinked tab keeps what it
     * shows; one that goes by the other windows from now on does so too, until something else is chosen in them.
     *
     * @param group {@link WorkspaceState#FOCUS_GROUP}, a colour, or null to unlink it
     */
    record LinkTab(String panelId, String tabId, String group) implements OfWindow { }

    /**
     * Take a tab out of its window into one of its own; everything it shows goes along. The only tab of a window stays, it has
     * a window of its own already. The answer refers to the new window.
     *
     * <p>No tab changes what it shows because of that. A view goes on being about the instrument of the window, and a tab with
     * an instrument of its own takes it along together with its chain. Only two windows with a plain chain always show the
     * same: where the tab and the one that is in front of the old window now have different instruments, a plain chain is
     * crossed out, so that they can be compared.
     *
     * @param tab   its name, see {@link PanelState#tabNames()}
     * @param place where the new window goes; null for {@link WindowPlace.Free}
     */
    record TakeOutTab(String panelId, String tab, WindowPlace place) implements OfWindow {
        public TakeOutTab {
            Objects.requireNonNull(panelId, "panelId");
            Objects.requireNonNull(tab, "tab");
            place = place == null ? new WindowPlace.Free() : place;
        }

        public TakeOutTab(String panelId, String tab) {
            this(panelId, tab, null);
        }
    }

    /**
     * Put a tab into another window that takes it ({@link PanelState#takes}), where it comes to the front, or to another place
     * in its own. A view shows the instrument of the window it stands in; a tab with an instrument of its own keeps it, by the
     * same rules as in {@link TakeOutTab}. A window that has given away its last tab is closed.
     *
     * @param toPanelId the window it goes to; its own to change the order
     * @param index     its place among the other tabs there; negative for the usual one
     */
    record MoveTab(String panelId, String tab, String toPanelId, int index) implements OfWindow {
        public MoveTab {
            Objects.requireNonNull(panelId, "panelId");
            Objects.requireNonNull(tab, "tab");
            Objects.requireNonNull(toPanelId, "toPanelId");
        }

        public MoveTab(String panelId, String tab, String toPanelId) {
            this(panelId, tab, toPanelId, -1);
        }
    }

    /** Bring a panel window to the front. */
    record FocusPanel(String panelId) implements OfWindow { }

    /** Patch chart settings of one panel or of all chart panels in a group; null fields are kept. */
    /** Null fields stay as they are; {@code overlays} replaces the whole indicator list when given. */
    record ConfigureChart(String panelId, String group, ChartRange range, AggregationPeriod period,
                          ChartStyle style, Boolean showVolume, List<PanelSettings.OverlaySpec> overlays, Boolean analysis,
                          Boolean contributions, Boolean productPrices)
            implements OfWindow {
        public ConfigureChart {
            if (panelId == null && group == null) throw new IllegalArgumentException("Panel or group is required.");
            overlays = overlays == null ? null : List.copyOf(overlays);
        }

        /** With a warrant or a certificate chosen: its own prices, or those of the share behind it. */
        public static ConfigureChart productPrices(String panelId, boolean own) {
            return new ConfigureChart(panelId, null, null, null, null, null, null, null, null, own);
        }

        public ConfigureChart(String panelId, String group, ChartRange range, AggregationPeriod period,
                              ChartStyle style, Boolean showVolume, List<PanelSettings.OverlaySpec> overlays, Boolean analysis,
                              Boolean contributions) {
            this(panelId, group, range, period, style, showVolume, overlays, analysis, contributions, null);
        }

        public ConfigureChart(String panelId, String group, ChartRange range, AggregationPeriod period,
                              ChartStyle style, Boolean showVolume, List<PanelSettings.OverlaySpec> overlays, Boolean analysis) {
            this(panelId, group, range, period, style, showVolume, overlays, analysis, null);
        }

        public ConfigureChart(String panelId, String group, ChartRange range, AggregationPeriod period,
                              ChartStyle style, Boolean showVolume, List<PanelSettings.OverlaySpec> overlays) {
            this(panelId, group, range, period, style, showVolume, overlays, null, null);
        }

        public ConfigureChart(String panelId, String group, ChartRange range, AggregationPeriod period,
                              ChartStyle style, Boolean showVolume) {
            this(panelId, group, range, period, style, showVolume, null, null, null);
        }
    }

    /**
     * Keep the settings a chart window has now, all of them at once: candles, indicators, comparisons and
     * patterns. What the window around it decides stays: the multi-timeframe analysis, the index contributions and
     * whether it shows a product's own prices.
     */
    record KeepChart(String panelId, PanelSettings.ChartSettings settings) implements OfWindow {
        public KeepChart {
            Objects.requireNonNull(panelId, "panelId");
            Objects.requireNonNull(settings, "settings");
        }
    }

    /**
     * Give a chart window a whole new look, e.g. that of a template: like {@link KeepChart}, and the index contributions
     * go along. Whether the window shows the multi-timeframe view and a product's own prices stays with the window.
     */
    record DressChart(String panelId, PanelSettings.ChartSettings settings) implements OfWindow {
        public DressChart {
            Objects.requireNonNull(panelId, "panelId");
            Objects.requireNonNull(settings, "settings");
        }
    }

    /** Change what one news window shows. */
    record ConfigureNews(String panelId, PanelSettings.NewsSettings settings) implements OfWindow {
        public ConfigureNews {
            Objects.requireNonNull(panelId, "panelId");
            Objects.requireNonNull(settings, "settings");
        }
    }

    /** Change the time a Time-&amp;-Sales panel looks back on and/or which trades it shows; null keeps the current value. */
    record ConfigureTimeAndSales(String panelId, TimeAndSalesWindow window, TradeFilter filter)
            implements OfWindow {
        public ConfigureTimeAndSales {
            Objects.requireNonNull(panelId, "panelId");
        }
    }

    /** Store the layout of one watchlist view: shown list, columns, sorting and collapsed groups. */
    record ConfigureWatchlist(String panelId, PanelSettings.WatchlistSettings settings) implements OfWindow {
        public ConfigureWatchlist {
            Objects.requireNonNull(panelId, "panelId");
            Objects.requireNonNull(settings, "settings");
        }
    }

    /** Turns a window "Unternehmen" to one of its tabs, where it stays. */
    record ConfigureCompany(String panelId, CompanyTab tab) implements OfWindow {
        public ConfigureCompany {
            Objects.requireNonNull(panelId, "panelId");
            Objects.requireNonNull(tab, "tab");
        }
    }

    /** Whether a window "Unternehmen" shows the balance sheet by quarters instead of by whole years, where a company reports them. */
    record ShowQuarters(String panelId, boolean quarters) implements OfWindow {
        public ShowQuarters {
            Objects.requireNonNull(panelId, "panelId");
        }
    }

    // ── Tool windows ───────────────────────────────────────────

    /**
     * Show or hide a panel in its tool slot. {@code toolId} is a panel id or a kind id such as
     * {@code "order"}; a missing single-instance kind is opened in its default slot.
     */
    record ShowTool(String toolId, boolean visible) implements WorkspaceCommand {
        public ShowTool {
            Objects.requireNonNull(toolId, "toolId");
        }
    }

    /**
     * Move a panel to a slot position or, with {@link ToolArrangement#CENTER}, into the central
     * area as a free window. The same instance is re-parented; nothing is recreated.
     */
    record MoveTool(String toolId, String slot, int index) implements WorkspaceCommand {
        public MoveTool {
            Objects.requireNonNull(toolId, "toolId");
            Objects.requireNonNull(slot, "slot");
        }
    }

    /** Replace the whole arrangement, used by the UI after a drag-and-drop; assistants use the fine-grained commands. */
    record ArrangeTools(ToolArrangement tools) implements WorkspaceCommand {
        public ArrangeTools {
            Objects.requireNonNull(tools, "tools");
        }
    }

    /** Remember a column width or the top share after the user dragged a divider. */
    record ResizeTools(String side, Double width, Double topShare) implements WorkspaceCommand {
        public ResizeTools {
            if (!ToolArrangement.SIDES.contains(side)) throw new IllegalArgumentException("Unknown side: " + side);
        }
    }

    // ── Perspectives ───────────────────────────────────────────

    /**
     * Open a new perspective from a template id (built-in or an open perspective) or blank.
     *
     * @param apart what its windows show stays in it, for windows that are not the user's own such as those of a
     *              lesson: neither its instrument in focus nor its colours reach the other perspectives
     */
    record CreatePerspective(String name, String templateId, boolean apart) implements WorkspaceCommand {
        public CreatePerspective(String name, String templateId) {
            this(name, templateId, false);
        }
    }

    record RenamePerspective(String perspectiveId, String name) implements WorkspaceCommand { }

    record DuplicatePerspective(String perspectiveId) implements WorkspaceCommand { }

    record ClosePerspective(String perspectiveId) implements WorkspaceCommand { }

    record ActivatePerspective(String perspectiveId) implements WorkspaceCommand { }

    /**
     * Give a built-in perspective the arrangement it came with. Its instrument and the settings of its
     * windows stay; windows that do not belong to it are closed.
     */
    record ResetPerspective(String perspectiveId) implements WorkspaceCommand { }

    record ReorderPerspectives(List<String> perspectiveIds) implements WorkspaceCommand {
        public ReorderPerspectives {
            perspectiveIds = List.copyOf(perspectiveIds);
        }
    }

    // ── Watchlist, order, news, session ────────────────────────

    /**
     * Add a listing; ISIN and WKN are optional and only kept for display in the quote table.
     *
     * @param watchlistId null for the list the user means when none is named, e.g. the standard list
     * @param place       where on the list; null for behind everything else
     */
    record AddToWatchlist(String watchlistId, String instrumentName, Listing listing, String isin, String wkn, WatchlistPlace place)
            implements WorkspaceCommand {
        public AddToWatchlist {
            Objects.requireNonNull(listing, "listing");
        }

        public AddToWatchlist(String watchlistId, String instrumentName, Listing listing, String isin, String wkn) {
            this(watchlistId, instrumentName, listing, isin, wkn, null);
        }

        public AddToWatchlist(String watchlistId, String instrumentName, Listing listing) {
            this(watchlistId, instrumentName, listing, "", "");
        }
    }

    /**
     * Add many values in one go, each into the group it carries; what stands on the list already stays as it is.
     *
     * @param newName makes a list of this name with the given id; null when it exists
     */
    record AddManyToWatchlist(String watchlistId, String newName, List<WatchlistEntry> entries) implements WorkspaceCommand {
        public AddManyToWatchlist {
            Objects.requireNonNull(watchlistId, "watchlistId");
            entries = List.copyOf(entries);
        }
    }

    record RemoveFromWatchlist(String watchlistId, String listingId) implements WorkspaceCommand { }

    /**
     * Put entries of a list somewhere else: on another list, into another group, in front of another entry. What is on the other
     * list already only leaves the first one.
     *
     * @param listingIds in the order in which they shall stand
     * @param place      where they go; null for behind everything else
     */
    record MoveWatchlistEntries(String fromId, String toId, List<String> listingIds, WatchlistPlace place) implements WorkspaceCommand {
        public MoveWatchlistEntries {
            Objects.requireNonNull(fromId, "fromId");
            Objects.requireNonNull(toId, "toId");
            listingIds = List.copyOf(listingIds);
        }
    }

    /** Delete a whole list; like every closing and removing it can be taken back with {@link Undo}. */
    record DeleteWatchlist(String watchlistId) implements WorkspaceCommand {
        public DeleteWatchlist {
            Objects.requireNonNull(watchlistId, "watchlistId");
        }
    }

    /** Take back the newest closing, removing, arranging or adding of many, see {@link UndoHistory}. */
    record Undo() implements WorkspaceCommand { }

    /**
     * Fill in the order ticket for an instrument without transmitting anything. The ticket opens and shows the
     * instrument whatever its chain is, and the windows linked with it go along; only then it hears of the fields, so
     * that they never stand beside another instrument. A field that is null stays as it is.
     *
     * @param listing      the venue the order is meant for; null for the usual one
     * @param instrumentId stands for the instrument where only a number of it is known
     */
    record PrepareOrder(Instrument instrument, Listing listing, String instrumentId, OrderDraft.Side side, OrderDraft.Type type,
                        BigDecimal quantity, BigDecimal limit, BigDecimal stop, LocalDate validUntil) implements WorkspaceCommand {
        public PrepareOrder {
            if (instrument == null && (instrumentId == null || instrumentId.isBlank())) {
                throw new IllegalArgumentException("Instrument or instrument id is required.");
            }
        }

        /** The ticket for this instrument, with nothing filled in yet. */
        public static PrepareOrder of(Instrument instrument, Listing listing) {
            return new PrepareOrder(instrument, listing, null, null, null, null, null, null, null);
        }

        public static PrepareOrder byId(String instrumentId) {
            return new PrepareOrder(null, null, instrumentId, null, null, null, null, null, null);
        }

        /** The same with these fields; null leaves one to the user. */
        public PrepareOrder with(OrderDraft.Side side, OrderDraft.Type type, BigDecimal quantity, BigDecimal limit) {
            return new PrepareOrder(instrument, listing, instrumentId, side, type, quantity, limit, stop, validUntil);
        }
    }

    /** Shows these news in the news window, which is opened or brought to the front for it, e.g. what a subscription brought. */
    record ShowNews(PanelSettings.NewsSettings settings) implements WorkspaceCommand {
        public ShowNews {
            Objects.requireNonNull(settings, "settings");
        }
    }

    /** Shows a report for reading in the news window, which is opened or brought to the front for it. */
    record OpenNewsArticle(String articleId) implements WorkspaceCommand { }

    record Connect() implements WorkspaceCommand { }

    record Disconnect() implements WorkspaceCommand { }
}
