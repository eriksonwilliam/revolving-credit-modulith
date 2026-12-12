package com.eriksonwilliam.revolvingcredit.creditline.application;

import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLine;
import java.time.Clock;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: abrir a linha de crédito pendente de um cliente recém-cadastrado.
 *
 * <p>Idempotente: o registro de publicações entrega eventos <em>pelo menos uma
 * vez</em>, então o mesmo cliente pode chegar mais de uma vez. A unicidade por
 * cliente é garantida pelo repositório (constraint da tabela), não por consulta
 * prévia, para não abrir janela de corrida entre duas entregas simultâneas.
 */
public class OpenCreditLine {

    private final CreditLineRepository repository;
    private final CreditLineIdGenerator ids;
    private final Clock clock;

    public OpenCreditLine(CreditLineRepository repository, CreditLineIdGenerator ids, Clock clock) {
        this.repository = repository;
        this.ids = ids;
        this.clock = clock;
    }

    /** @return {@code true} se abriu a linha; {@code false} se o cliente já tinha uma */
    @Transactional
    public boolean execute(UUID customerId) {
        return repository.addIfAbsent(CreditLine.open(ids.next(), customerId, clock.instant()));
    }
}
