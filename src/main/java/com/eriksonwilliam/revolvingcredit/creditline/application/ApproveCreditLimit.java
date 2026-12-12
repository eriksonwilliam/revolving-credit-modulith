package com.eriksonwilliam.revolvingcredit.creditline.application;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Clock;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: aprovar o limite de crédito de um cliente.
 *
 * <p>O valor vem de quem chama; este caso de uso não decide quanto conceder.
 *
 * <p>Gravação da aprovação e publicação de {@code CreditLimitApproved} acontecem
 * na mesma transação: se ela falhar, nem a aprovação nem a publicação existem.
 * Duas aprovações simultâneas da mesma linha não geram dois eventos: a segunda
 * falha no controle de versão do repositório e sua transação é desfeita.
 */
public class ApproveCreditLimit {

    private final CreditLineRepository repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ApproveCreditLimit(CreditLineRepository repository, ApplicationEventPublisher events, Clock clock) {
        this.repository = repository;
        this.events = events;
        this.clock = clock;
    }

    /** @return identificador da linha aprovada */
    @Transactional
    public UUID execute(ApproveCreditLimitCommand command) {
        var limit = Money.ofExact(command.amount(), command.currency());
        var creditLine = repository.findByCustomerId(command.customerId())
                .orElseThrow(() -> new CreditLineNotFoundException(command.customerId()));

        creditLine.approve(limit, clock.instant());
        repository.update(creditLine);
        creditLine.pullDomainEvents().forEach(events::publishEvent);
        return creditLine.id().value();
    }
}
