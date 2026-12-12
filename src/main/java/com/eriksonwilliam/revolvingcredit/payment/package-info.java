/**
 * Módulo Payment.
 *
 * <p>Nesta versão, só registra a fatura a pagar a partir do evento público
 * {@code InvoiceClosed} do {@code billing}, de forma idempotente pelo id da
 * fatura. É dono da tabela {@code payable_invoice}; nenhum outro módulo a
 * acessa.
 *
 * <p>Sem nenhuma regra de pagamento: não há recebimento, baixa, liberação de
 * limite, vencimento nem pagamento mínimo. Limitação explícita desta versão.
 *
 * <p>Não publica API: todos os subpacotes são internos. Só o adapter de entrada
 * em {@code infrastructure} conhece o {@code billing}. {@code shared} é
 * declarado porque o Spring Modulith exige listar também módulos abertos
 * quando a lista é explícita.
 */
@ApplicationModule(displayName = "Payment", allowedDependencies = {"billing", "shared"})
package com.eriksonwilliam.revolvingcredit.payment;

import org.springframework.modulith.ApplicationModule;
