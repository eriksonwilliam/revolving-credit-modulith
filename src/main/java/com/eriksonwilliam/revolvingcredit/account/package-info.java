/**
 * Módulo Account.
 *
 * <p>Conta rotativa do titular: limite total, saldo devedor e limite reservado.
 * O disponível é sempre {@code limite total - saldo devedor - reservado} e nunca
 * fica negativo. É dono das tabelas {@code account} e
 * {@code account_limit_reservation} e {@code account_payment}; nenhum outro
 * módulo as acessa.
 *
 * <p>API publicada: somente o pacote raiz, com as portas
 * {@link com.eriksonwilliam.revolvingcredit.account.AccountLimits} (reserva, usada
 * pelo {@code purchase}) e
 * {@link com.eriksonwilliam.revolvingcredit.account.AccountBilling} (faturamento
 * do ciclo, usada pelo {@code billing}) e
 * {@link com.eriksonwilliam.revolvingcredit.account.AccountPayments} (baixa de
 * pagamento, usada pelo {@code payment}), seus pedidos e resultados e as
 * exceções de recusa. Os subpacotes são internos.
 *
 * <p>A conta nasce do evento público {@code CreditLimitApproved} do
 * {@code creditline}, consumido pelo adapter de entrada em
 * {@code infrastructure}. {@code shared} é declarado porque o Spring Modulith
 * exige listar também módulos abertos quando a lista é explícita.
 */
@ApplicationModule(displayName = "Account", allowedDependencies = {"creditline", "shared"})
package com.eriksonwilliam.revolvingcredit.account;

import org.springframework.modulith.ApplicationModule;
