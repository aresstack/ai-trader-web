package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;

/**
 * A running product the user holds, and how it stands.
 *
 * @param key       its strongest identifier
 * @param place     names the account it lies in
 * @param depot     what a hint adds to its name; empty for the depot of the bank
 */
record OwnProduct(String key, String place, String depot, ProductSituation situation) {
    ProductLink link() {
        return situation.link();
    }

    /** "Discount-Call auf Demo Industrie AG (Übung)". */
    String title() {
        return ProductText.title(link()) + (depot.isEmpty() ? "" : " (" + depot + ")");
    }

    /** One line among several products. */
    String line(String what) {
        return ProductText.brief(link()) + (depot.isEmpty() ? "" : ", " + depot) + ": " + what;
    }
}
