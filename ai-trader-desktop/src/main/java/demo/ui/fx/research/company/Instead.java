package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.workspace.PanelKind;

/** Where the user finds the companies in something that is none itself, e.g. the shares of an index. */
record Instead(String text, PanelKind kind) {
    /** Null for whatever has no companies in it. */
    static Instead of(SecurityForm form) {
        return form == SecurityForm.INDEX ? new Instead("Aktien ansehen", PanelKind.INDICES)
                : form == SecurityForm.FUND ? new Instead("Was er enthält", PanelKind.STOCK_BRIEFING) : null;
    }
}
