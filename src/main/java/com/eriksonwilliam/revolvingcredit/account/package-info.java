/**
 * Módulo Account.
 *
 * <p>Conta rotativa: saldo devedor e limite disponível derivados dos lançamentos.
 *
 * <p>Nenhuma dependência de outro módulo é permitida até que uma fase a declare
 * explicitamente em {@code allowedDependencies}.
 */
@ApplicationModule(displayName = "Account", allowedDependencies = {})
package com.eriksonwilliam.revolvingcredit.account;

import org.springframework.modulith.ApplicationModule;
