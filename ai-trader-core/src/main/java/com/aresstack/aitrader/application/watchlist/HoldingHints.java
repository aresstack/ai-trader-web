package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** Values the user holds at the moment. Whoever knows the depot tells it here whenever a position changes. */
public final class HoldingHints implements WatchHints.Source {
    /**
     * One position.
     *
     * @param averageCost what one piece cost on average, in the currency of the account; may be null
     */
    public record Holding(BigDecimal quantity, BigDecimal averageCost, String currency) {
    }

    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final CurrencyRates rates;
    private volatile Map<String, Holding> held = Map.of();

    /** Says how a holding stands only where its price is in the currency of the account. */
    public HoldingHints() {
        this(CurrencyRates.none());
    }

    /** @param rates for prices in another currency than the one of the account; asked for as long as the program runs */
    public HoldingHints(CurrencyRates rates) {
        this.rates = Objects.requireNonNull(rates, "rates");
        rates.onChange(() -> {
            if (!held.isEmpty()) listeners.forEach(Runnable::run);
        });
    }

    /** @param positions everything that is held, by the provider's id of the security */
    public void held(Map<String, Holding> positions) {
        Map<String, Holding> next = Map.copyOf(positions);
        if (next.equals(held)) return;
        held = next;
        listeners.forEach(Runnable::run);
    }

    @Override public List<WatchHint> hints(Watched value) {
        Holding holding = held.get(value.entry().listing().instrumentId());
        if (holding == null || holding.quantity() == null || holding.quantity().signum() <= 0) return List.of();
        String text = "im Depot";
        String detail = "Du hältst " + BriefingText.number(holding.quantity(), holding.quantity().stripTrailingZeros().scale() > 0 ? 3 : 0) + " Stück";
        BigDecimal cost = holding.averageCost();
        if (cost != null && cost.signum() > 0) {
            detail += ", gekauft zu im Mittel " + BriefingText.price(cost, holding.currency());
            boolean foreign = !value.entry().listing().currency().equalsIgnoreCase(holding.currency());
            // Two currencies cannot be held against each other without a rate.
            BigDecimal last = value.last().flatMap(price -> foreign ? rates.rate(value.entry().listing().currency(), holding.currency()).map(rate -> rate.convert(price))
                    : Optional.of(price)).orElse(null);
            if (last != null) {
                String result = BriefingText.signed((last.doubleValue() / cost.doubleValue() - 1) * 100);
                text += ", " + result;
                detail += (foreign ? "; in " + CurrencyNotes.name(holding.currency()) + " gerechnet steht der Kurs seitdem bei " : "; der Kurs steht seitdem bei ") + result;
            }
        }
        return List.of(new WatchHint(WatchHint.KNOW, WatchHint.Symbol.HOLDING, text, detail + ".", WorkspaceCommand.OpenPanel.of(PanelKind.PORTFOLIO)));
    }

    @Override public Subscription onChange(Runnable changed) {
        listeners.add(changed);
        return () -> listeners.remove(changed);
    }
}
