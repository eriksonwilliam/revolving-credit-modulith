package com.eriksonwilliam.revolvingcredit.billing.application;

import com.eriksonwilliam.revolvingcredit.account.AccountBilling;
import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.BilledCycle;
import com.eriksonwilliam.revolvingcredit.account.CycleAlreadyBilledException;
import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceClosingRefusedException.Reason;
import com.eriksonwilliam.revolvingcredit.billing.domain.Invoice;
import com.eriksonwilliam.revolvingcredit.billing.domain.InvoiceLine;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: fechar a fatura do ciclo (cliente, corte).
 *
 * <p>Tudo numa transação: reserva do ciclo, faturamento na conta (reservado
 * vira saldo devedor), gravação da fatura e publicação de {@code InvoiceClosed}.
 * Se qualquer passo falhar, nada fica.
 *
 * <p>Idempotente por ciclo: fechar de novo um ciclo já fechado devolve a fatura
 * existente, sem faturar de novo nem publicar outro evento. Dois fechamentos
 * simultâneos do mesmo ciclo são serializados pela unicidade (cliente, corte):
 * o segundo espera o primeiro e devolve a fatura dele.
 *
 * <p>Ordem dos locks, sempre a mesma: primeiro a chave (cliente, corte) da
 * fatura, depois a linha da conta. A compra só toma o lock da conta, então não
 * há ciclo de espera entre fechamento e compra.
 */
public class CloseInvoice {

    private final InvoiceRepository repository;
    private final InvoiceIdGenerator ids;
    private final AccountBilling accountBilling;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CloseInvoice(InvoiceRepository repository, InvoiceIdGenerator ids, AccountBilling accountBilling,
            ApplicationEventPublisher events, Clock clock) {
        this.repository = repository;
        this.ids = ids;
        this.accountBilling = accountBilling;
        this.events = events;
        this.clock = clock;
    }

    /**
     * @param cycleEnd corte do ciclo, exclusivo; não pode ser posterior ao instante do fechamento
     * @return a fatura fechada agora, ou a já existente se o ciclo estava fechado
     * @throws InvoiceClosingRefusedException se o corte estiver no futuro, não for posterior ao último
     *         corte fechado ou o cliente não tiver conta
     */
    @Transactional
    public Invoice execute(UUID customerId, Instant cycleEnd) {
        return close(customerId, cycleEnd).invoice();
    }

    /**
     * Igual a {@link #execute}, dizendo também se a fatura foi fechada agora ou
     * devolvida por idempotência: quem mede faturas fechadas não conta a repetição.
     */
    @Transactional
    public InvoiceClosing close(UUID customerId, Instant cycleEnd) {
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(cycleEnd, "cycleEnd");
        var now = clock.instant();
        if (cycleEnd.isAfter(now)) {
            throw new InvoiceClosingRefusedException(Reason.CYCLE_END_IN_FUTURE, null);
        }

        var id = ids.next();
        if (!repository.claimCycle(id, customerId, cycleEnd, now)) {
            return new InvoiceClosing(repository.findByCycle(customerId, cycleEnd).orElseThrow(), false);
        }

        var billed = bill(customerId, cycleEnd);
        var invoice = Invoice.close(id, customerId, cycleEnd, billed.total().currency(),
                billed.reservations().stream()
                        .map(reservation -> new InvoiceLine(reservation.reservationId(), reservation.amount(),
                                reservation.reservedAt()))
                        .toList(),
                now);

        repository.complete(invoice);
        invoice.pullDomainEvents().forEach(events::publishEvent);
        return new InvoiceClosing(invoice, true);
    }

    private BilledCycle bill(UUID customerId, Instant cycleEnd) {
        try {
            return accountBilling.bill(customerId, cycleEnd);
        } catch (AccountNotFoundException refused) {
            throw new InvoiceClosingRefusedException(Reason.ACCOUNT_NOT_FOUND, refused);
        } catch (CycleAlreadyBilledException refused) {
            throw new InvoiceClosingRefusedException(Reason.CYCLE_END_NOT_AFTER_LAST_CLOSED, refused);
        }
    }
}
