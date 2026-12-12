package com.eriksonwilliam.revolvingcredit.account;

/**
 * Porta publicada pelo {@code account} para reservar limite.
 *
 * <p>Precisa ser chamada dentro de uma transação existente: a reserva só é
 * atômica com o registro de quem pede (por exemplo, a compra) se as duas
 * gravações estiverem na mesma transação. Chamada sem transação falha.
 *
 * <p>Reservas da mesma conta são serializadas por lock na linha da conta: duas
 * reservas que cabem juntas no disponível passam; se só uma cabe, a outra é
 * recusada.
 */
public interface AccountLimits {

    /**
     * Reserva o valor no limite disponível da conta do cliente.
     *
     * @throws AccountNotFoundException se o cliente não tiver conta
     * @throws InsufficientAvailableLimitException se o valor for maior que o disponível
     * @throws com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException se a moeda
     *         não for a da conta
     */
    void reserve(LimitReservation reservation);
}
