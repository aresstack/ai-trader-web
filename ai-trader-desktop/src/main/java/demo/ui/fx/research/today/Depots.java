package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.cards.DepotCard;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.practice.PracticeDesk;

/**
 * Chooses the depot a card speaks of. The windows for depot and orders show one depot at a time, the one chosen for the
 * whole program, so a click on the other card has to choose first. Used on the JavaFX thread.
 *
 * @param practice null while the program has no practice account
 */
record Depots(AccountOverviewController accounts, PracticeDesk practice) {
    /** @param card the key of the depot card; anything else leaves the choice as it is */
    void choose(String card) {
        AccountId account = switch (card) {
            case DepotCard.KEY -> accounts.bankAccountProperty().get();
            case DepotCard.PRACTICE -> practice == null ? null : practice.account();
            default -> null;
        };
        if (account == null) return;
        // The practice account stands there before anybody has chosen it; only a choice is remembered. A depot of the broker would just be loaded again.
        if (PracticeAccounts.isPractice(account) || !account.equals(accounts.selectedProperty().get())) accounts.select(account);
    }
}
