package demo.ui.fx.setup.access;

import java.util.Objects;

/**
 * Whether an access works, and if not, what is wrong with it.
 *
 * @param text   the state in a few words, as it stands in the list
 * @param reason what more there is to say, e.g. why a provider refused; may be empty
 */
public record AccessState(Kind kind, String text, String reason) {
    public enum Kind {
        WORKS("funktioniert"),
        /** The key, the address or the coupling is not there. */
        MISSING("fehlt"),
        /** What the provider gives in a day, or what was paid for, is used up. */
        USED_UP("Tageslimit erreicht"),
        /** The provider does not accept what was entered. */
        REFUSED("Schlüssel abgelehnt"),
        /** The key lies in KeePass, and KeePass does not answer. */
        CLOSED("KeePass ist zu"),
        SIGNED_OUT("nicht angemeldet"),
        /** Everything is there, but nothing comes. */
        SILENT("antwortet nicht"),
        /** Switched off by the user, which is a choice and no fault. */
        OFF("ausgeschaltet"),
        UNTRIED("noch nicht geprüft"),
        CHECKING("wird geprüft …");

        private final String text;

        Kind(String text) {
            this.text = text;
        }
    }

    public AccessState {
        Objects.requireNonNull(kind, "kind");
        text = text == null || text.isBlank() ? kind.text : text.strip();
        reason = reason == null ? "" : reason.strip();
    }

    public static AccessState of(Kind kind) {
        return of(kind, "");
    }

    public static AccessState of(Kind kind, String reason) {
        return new AccessState(kind, "", reason);
    }

    /** The same state in other words. */
    public AccessState saying(String words) {
        return new AccessState(kind, words, reason);
    }

    public boolean works() {
        return kind == Kind.WORKS;
    }

    /** Whether the user can do something about it: enter a key, open KeePass, log in. */
    public boolean waitsForTheUser() {
        return switch (kind) {
            case MISSING, REFUSED, CLOSED, SIGNED_OUT, OFF -> true;
            case WORKS, USED_UP, SILENT, UNTRIED, CHECKING -> false;
        };
    }
}
