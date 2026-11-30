package com.sellerdesk.invoice.service;

import java.util.Optional;

/**
 * Gets the shop logo for a printed document (docs/modules/INVOICE.md §7). Never throws: any
 * problem means "no logo", because a broken image host must not stop anyone from printing.
 */
public interface LogoFetcher {

    /**
     * @param logoUrl the stored public logo URL, or {@code null}
     * @return PNG bytes of a small version of the logo, or empty
     */
    Optional<byte[]> fetch(String logoUrl);
}
