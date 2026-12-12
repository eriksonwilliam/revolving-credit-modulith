package com.eriksonwilliam.revolvingcredit.account.infrastructure;

import com.eriksonwilliam.revolvingcredit.account.application.OpenAccount;
import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Adapter de entrada: traduz o evento público do {@code creditline} para o caso
 * de uso. É o único ponto do módulo que conhece o {@code creditline}.
 *
 * <p>Roda depois do commit da aprovação, em outra thread e transação própria.
 * Reentregas são inofensivas porque {@link OpenAccount} é idempotente.
 */
class CreditLimitApprovedListener {

    private final OpenAccount openAccount;

    CreditLimitApprovedListener(OpenAccount openAccount) {
        this.openAccount = openAccount;
    }

    @ApplicationModuleListener
    public void on(CreditLimitApproved event) {
        openAccount.execute(event.customerId(), event.creditLineId(), event.approvedLimit());
    }
}
