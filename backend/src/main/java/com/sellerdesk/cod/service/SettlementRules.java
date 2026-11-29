package com.sellerdesk.cod.service;

import com.sellerdesk.cod.model.Settlement;
import com.sellerdesk.cod.model.SettlementStatus;
import java.util.EnumSet;
import java.util.Set;

/** Which status allows what (docs/modules/COD.md §4), in one place for the service and the buttons. */
public final class SettlementRules {

    /** Payments are recorded until the courier has paid (also while disputed). */
    public static final Set<SettlementStatus> ACCEPTS_PAYMENTS =
            EnumSet.of(SettlementStatus.PENDING, SettlementStatus.PARTIAL, SettlementStatus.DISPUTED);

    public static final Set<SettlementStatus> DISPUTABLE =
            EnumSet.of(SettlementStatus.PENDING, SettlementStatus.PARTIAL, SettlementStatus.SETTLED);

    private SettlementRules() {
    }

    public static boolean acceptsPayments(SettlementStatus status) {
        return ACCEPTS_PAYMENTS.contains(status);
    }

    public static boolean canDispute(SettlementStatus status) {
        return DISPUTABLE.contains(status);
    }

    /** Only a settlement made by mistake: still PENDING and nothing paid. */
    public static boolean canVoid(Settlement s) {
        return s.getStatus() == SettlementStatus.PENDING && s.getPayments().isEmpty();
    }
}
