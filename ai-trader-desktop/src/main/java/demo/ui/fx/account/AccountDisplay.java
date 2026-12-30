package demo.ui.fx.account;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;

/** Names an account for the user. For local presentation only. */
public final class AccountDisplay {
    private static volatile PracticeBroker practice;

    private AccountDisplay() {}

    /** The practice accounts go by the names the user gives them; null at the end of the program. */
    public static void practice(PracticeBroker broker) {
        practice = broker;
    }

    /** The bank's number, or the name of a practice account, which always says that it is one. */
    public static String identifier(AccountId account) {
        if (account == null) return "-";
        if (!PracticeAccounts.isPractice(account)) return account.value();
        PracticeBroker broker = practice;
        String name;
        try {
            name = broker == null ? PracticeAccount.USUAL_NAME : broker.name(account);
        } catch (IllegalArgumentException deleted) {
            name = PracticeAccount.USUAL_NAME;
        }
        String owner = owner(account);
        if (!owner.isEmpty()) return name.toLowerCase(java.util.Locale.GERMAN).contains("musterdepot") ? name : "Musterdepot " + name;
        return name.toLowerCase(java.util.Locale.GERMAN).contains("übung") ? name : "Übung: " + name;
    }

    /** Who trades in a practice account instead of the user; empty for the user's own and for a depot of the bank. */
    public static String owner(AccountId account) {
        PracticeBroker broker = practice;
        if (broker == null || !PracticeAccounts.isPractice(account)) return "";
        try {
            return broker.owner(account);
        } catch (IllegalArgumentException deleted) {
            return "";
        }
    }
}
