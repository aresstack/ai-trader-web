package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.research.sectors.IndexSectorSource;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Market capitalisation and industry from the company data the application has already stored.
 * Reading never asks the provider; a newer snapshot replaces the remembered one.
 */
public final class StoredMasterData implements IndexSectorSource.MasterData {
    static final String CAP_LABEL = "Marktkapital.";
    private static final Pattern CURRENCY = Pattern.compile("\\b([A-Z]{3})\\b");

    private final SecurityInformation information;
    private final Map<String, Optional<IndexSectorSource.Profile>> known = new ConcurrentHashMap<>();

    public StoredMasterData(SecurityInformation information) {
        this.information = information;
        information.observe(event -> {
            if (event instanceof SecurityInformation.Event.FundamentalsUpdated updated) known.remove(updated.snapshot().isin());
        });
    }

    @Override public Optional<IndexSectorSource.Profile> of(String isin) {
        return known.computeIfAbsent(isin, key -> information.fundamentals(key).flatMap(StoredMasterData::profile));
    }

    /** Empty when the snapshot holds neither a capitalisation nor an industry. */
    static Optional<IndexSectorSource.Profile> profile(SecurityFundamentals snapshot) {
        if (!snapshot.available()) return Optional.empty();
        FundamentalFigure figure = snapshot.figure(CAP_LABEL, "").filter(FundamentalFigure::present).orElse(null);
        BigDecimal cap = figure == null ? null : figure.baseValue();
        String currency = null;
        if (figure != null) {
            Matcher matcher = CURRENCY.matcher(figure.unit() + " " + figure.rawText());
            if (matcher.find()) currency = matcher.group(1);
        }
        String industry = snapshot.profile().branch().isBlank() ? null : snapshot.profile().branch().strip();
        if (cap == null && industry == null) return Optional.empty();
        return Optional.of(new IndexSectorSource.Profile(cap != null && cap.signum() > 0 ? cap : null, currency, industry));
    }
}
