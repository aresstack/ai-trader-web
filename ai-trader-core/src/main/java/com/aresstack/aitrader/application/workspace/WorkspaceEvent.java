package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Facts about one perspective, emitted after its state changed. Market data never travels here. */
public sealed interface WorkspaceEvent {
    long version();

    /** @param sourcePanelId panel that triggered the change; null for tools, chat or MCP */
    record InstrumentSelected(long version, String group, Selection selection, String sourcePanelId)
            implements WorkspaceEvent { }

    record ListingSelected(long version, String group, Selection selection, String sourcePanelId)
            implements WorkspaceEvent { }

    record SelectionFailed(long version, String group, String message) implements WorkspaceEvent { }

    /**
     * The lists of a group, or of one window, are narrowed to something else, or the user chose the same once more.
     *
     * @param sourcePanelId window it was chosen in; null for tools, chat or MCP
     */
    record ScopeChanged(long version, String group, MarketScope scope, String sourcePanelId) implements WorkspaceEvent { }

    record PanelOpened(long version, PanelState panel) implements WorkspaceEvent { }

    record PanelClosed(long version, String panelId) implements WorkspaceEvent { }

    record PanelDockingChanged(long version, PanelState panel) implements WorkspaceEvent { }

    record PanelConfigured(long version, PanelState panel) implements WorkspaceEvent { }

    record PanelMoved(long version, PanelState panel) implements WorkspaceEvent { }

    record PanelFocused(long version, String panelId) implements WorkspaceEvent { }

    /**
     * A tab stands in another window from now on, and everything it shows goes with it. What becomes of the two windows is
     * told right after it.
     *
     * @param tab  its name in the window it has left, see {@link PanelState#tabNames()}
     * @param name its name in the one it stands in now; another one only where that window had one of the same name
     */
    record TabMoved(long version, String fromPanelId, String tab, String toPanelId, String name) implements WorkspaceEvent { }

    record PanelMinimized(long version, PanelState panel) implements WorkspaceEvent { }

    record ToolsChanged(long version, ToolArrangement tools) implements WorkspaceEvent { }

    record LayoutReplaced(long version, WorkspaceState state) implements WorkspaceEvent { }

    record ConnectionChanged(long version, ConnectionState connection) implements WorkspaceEvent { }

    record NewsArticleOpened(long version, String articleId) implements WorkspaceEvent { }

    /**
     * Non-binding order fields for the order ticket, which shows this instrument by now; nothing is transmitted.
     *
     * @param selection what the fields are for
     */
    record OrderDraftPrepared(long version, Selection selection, OrderDraft.Side side, OrderDraft.Type type,
                              BigDecimal quantity, BigDecimal limit, BigDecimal stop, LocalDate validUntil)
            implements WorkspaceEvent { }

    record WatchlistChanged(long version, String watchlistId) implements WorkspaceEvent { }
}
