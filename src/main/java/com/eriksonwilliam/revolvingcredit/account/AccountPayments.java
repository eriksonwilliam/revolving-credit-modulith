package com.eriksonwilliam.revolvingcredit.account;

/**
 * Porta publicada pelo {@code account} para aplicar um pagamento ao saldo devedor.
 *
 * <p>O saldo devedor cai pelo valor pago e o disponível sobe o mesmo tanto.
 * Cada pagamento é aplicado uma única vez: o id do pagamento é chave no
 * registro da conta.
 *
 * <p>Precisa ser chamada dentro de uma transação existente, para que a baixa
 * seja confirmada ou desfeita junto com o registro do pagamento de quem chama.
 * Usa o mesmo lock na linha da conta que a reserva e o faturamento.
 */
public interface AccountPayments {

    /**
     * @throws AccountNotFoundException se o cliente não tiver conta
     * @throws PaymentExceedsOutstandingBalanceException se o valor for maior que o saldo devedor
     * @throws com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException se a moeda
     *         não for a da conta
     */
    void applyPayment(BalancePayment payment);
}
