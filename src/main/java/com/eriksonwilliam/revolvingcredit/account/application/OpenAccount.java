package com.eriksonwilliam.revolvingcredit.account.application;

import com.eriksonwilliam.revolvingcredit.account.domain.Account;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Clock;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: abrir a conta rotativa quando o limite é aprovado.
 *
 * <p>Idempotente: o evento de aprovação é entregue <em>pelo menos uma vez</em>.
 * A unicidade por linha de crédito e por cliente é garantida pelas constraints
 * da tabela, sem consulta prévia, para não abrir janela de corrida entre duas
 * entregas simultâneas.
 */
public class OpenAccount {

    private final AccountRepository repository;
    private final AccountIdGenerator ids;
    private final Clock clock;

    public OpenAccount(AccountRepository repository, AccountIdGenerator ids, Clock clock) {
        this.repository = repository;
        this.ids = ids;
        this.clock = clock;
    }

    /** @return {@code true} se abriu a conta; {@code false} se ela já existia */
    @Transactional
    public boolean execute(UUID customerId, UUID creditLineId, Money approvedLimit) {
        return repository.addIfAbsent(Account.open(ids.next(), customerId, creditLineId, approvedLimit,
                clock.instant()));
    }
}
