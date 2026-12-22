package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.util.Locale;

/**
 * The product group a tariff rule names ("WARRANT", "CERTIFICATE", "SHARE"), derived from the
 * product's terms or, without terms, from the provider's category text. Empty when neither tells:
 * a tariff that depends on the group then answers "unknown" instead of a guessed fee.
 */
final class ProductGroups {
    static final String WARRANT = "WARRANT";
    static final String CERTIFICATE = "CERTIFICATE";
    static final String SHARE = "SHARE";

    private ProductGroups() {
    }

    static String of(DerivativeTerms terms, Instrument instrument) {
        if (terms != null && terms.type() != null) {
            return switch (terms.type()) {
                case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT -> WARRANT;
                case TURBO_LONG, TURBO_SHORT, OTHER_CERTIFICATE -> CERTIFICATE;
                case UNDERLYING -> SHARE;
                case UNKNOWN -> ofText(instrument);
            };
        }
        return ofText(instrument);
    }

    private static String ofText(Instrument instrument) {
        if (instrument == null) return "";
        String type = instrument.type().toLowerCase(Locale.ROOT);
        if (type.contains("optionsschein") || type.contains("warrant")) return WARRANT;
        if (type.contains("zertifikat") || type.contains("certificate") || type.contains("knock")) return CERTIFICATE;
        if (type.contains("aktie") || type.contains("share") || type.contains("stock")) return SHARE;
        return "";
    }
}
