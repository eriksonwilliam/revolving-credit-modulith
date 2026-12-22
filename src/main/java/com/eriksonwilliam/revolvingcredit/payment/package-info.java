/**
 * Módulo Payment.
 *
 * <p>Registra a fatura a pagar a partir de {@code invoice-closed.v1} (grupo
 * Kafka {@code payment}), de forma idempotente pelo id da fatura, e recebe
 * pagamentos totais ou parciais sobre ela. A baixa no saldo devedor usa a porta
 * pública {@code AccountPayments} do {@code account}, na mesma transação, e
 * publica {@link com.eriksonwilliam.revolvingcredit.payment.PaymentApplied}.
 * É dono das tabelas {@code payable_invoice}, {@code invoice_payment} e
 * {@code payment_rejected_event}; nenhum outro módulo as acessa.
 *
 * <p>Sem saldo credor, vencimento, pagamento mínimo nem encargo: limitação
 * explícita desta versão.
 *
 * <p>API publicada: somente o evento {@code PaymentApplied}, no pacote raiz. O
 * adapter Kafka em {@code infrastructure} usa o DTO público de transporte do
 * {@code billing}; o módulo não consome eventos internos de {@code InvoiceClosed}.
 * {@code shared} é declarado porque o Spring Modulith exige listar também
 * módulos abertos quando a lista é explícita.
 */
@ApplicationModule(displayName = "Payment", allowedDependencies = {"billing", "account", "shared"})
package com.eriksonwilliam.revolvingcredit.payment;

import org.springframework.modulith.ApplicationModule;
