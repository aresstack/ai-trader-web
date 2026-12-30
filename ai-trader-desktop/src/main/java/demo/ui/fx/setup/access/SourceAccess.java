package demo.ui.fx.setup.access;

import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceStatus;
import demo.ui.fx.setup.access.AccessState.Kind;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * The access to a provider of data. How it does is known from the register, which learns it from every request
 * the program makes anyway; a check asks one small question.
 */
public final class SourceAccess extends Access {
    /** The word all providers with a daily allowance use when it is spent. */
    static final String DAY = "Tageskontingent";

    private final DataSources sources;
    private final KeePassAccess keePass;
    private final Entry entry;
    private final Consumer<Boolean> choice;

    /**
     * @param offer  its id is the one of the provider in the register
     * @param choice switches it on or off; null for a provider that is asked whenever its access is there
     */
    public SourceAccess(Offer offer, DataSources sources, KeePassAccess keePass, Entry entry, Consumer<Boolean> choice) {
        super(offer);
        this.sources = sources;
        this.keePass = keePass;
        this.entry = entry;
        this.choice = choice;
        sources.observe(status -> {
            if (status.source().id().equals(offer.id())) changed();
        });
    }

    @Override protected AccessState known() {
        // The figures of a company come without the contact line, its reports do not.
        if (!entry.secret() && entry.now().get().isBlank()) return AccessState.of(Kind.MISSING);
        AccessState told = sources.of(id()).map(SourceAccess::state).orElse(AccessState.of(Kind.UNTRIED));
        // Without a coupling there is no key either; "closed" would send the user to open something in vain.
        return told.kind() == Kind.CLOSED && !keePass.coupled() ? AccessState.of(Kind.MISSING, told.reason()) : told;
    }

    @Override protected AccessState ask() {
        sources.check(id());
        return known();
    }

    @Override public Optional<Entry> entry() {
        return Optional.of(entry);
    }

    @Override public Optional<Consumer<Boolean>> choice() {
        return Optional.ofNullable(choice);
    }

    static AccessState state(SourceStatus status) {
        String reason = status.reason();
        return switch (status.state()) {
            case DELIVERS, EMPTY -> AccessState.of(Kind.WORKS);
            case PARTLY -> AccessState.of(Kind.WORKS, reason).saying("funktioniert teilweise");
            case ASKING -> AccessState.of(Kind.CHECKING);
            case UNTRIED -> AccessState.of(Kind.UNTRIED);
            case OFF -> AccessState.of(Kind.OFF);
            case WAITS -> AccessState.of(switch (status.help()) {
                case KEEPASS -> Kind.CLOSED;
                case LOGIN -> Kind.SIGNED_OUT;
                default -> Kind.MISSING;
            }, reason);
            case FAILED -> AccessState.of(status.help() == SourceNeed.Kind.KEY ? Kind.REFUSED
                    : reason.contains(DAY) ? Kind.USED_UP : Kind.SILENT, reason);
        };
    }
}
