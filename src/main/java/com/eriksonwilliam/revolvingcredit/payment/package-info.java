/**
 * Módulo Payment.
 *
 * <p>Recebimento de pagamentos e sua alocação sobre a fatura e o saldo.
 *
 * <p>Nenhuma dependência de outro módulo é permitida até que uma fase a declare
 * explicitamente em {@code allowedDependencies}.
 */
@ApplicationModule(displayName = "Payment", allowedDependencies = {})
package com.eriksonwilliam.revolvingcredit.payment;

import org.springframework.modulith.ApplicationModule;
