package com.eriksonwilliam.revolvingcredit.account;

import java.time.Instant;
import java.util.UUID;

/**
 * Porta publicada pelo {@code account} para faturar um ciclo.
 *
 * <p>Transforma em saldo devedor as reservas ainda não faturadas feitas antes
 * do corte e libera o mesmo valor do reservado: o disponível não muda. Cada
 * reserva é faturada uma única vez.
 *
 * <p>Precisa ser chamada dentro de uma transação existente, para que o
 * faturamento seja confirmado ou desfeito junto com a fatura de quem chama.
 * Usa o mesmo lock na linha da conta que a reserva: uma reserva concorrente
 * espera o faturamento terminar e recebe um instante posterior ao corte, então
 * cai no ciclo seguinte.
 */
public interface AccountBilling {

    /**
     * Fatura as reservas da conta do cliente feitas antes de {@code cycleEnd}.
     *
     * @param cycleEnd corte do ciclo, exclusivo: reservas feitas nesse instante ficam para o próximo ciclo
     * @throws AccountNotFoundException se o cliente não tiver conta
     * @throws CycleAlreadyBilledException se o corte não for posterior ao último corte faturado
     */
    BilledCycle bill(UUID customerId, Instant cycleEnd);
}
