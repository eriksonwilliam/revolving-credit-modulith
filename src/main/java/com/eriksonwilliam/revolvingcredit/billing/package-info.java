/**
 * Módulo Billing.
 *
 * <p>Fechamento de fatura do ciclo: soma as compras do ciclo, que o
 * {@code account} transforma de reservado em saldo devedor, grava a fatura e
 * publica {@link com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed}. É dono
 * das tabelas {@code invoice} e {@code invoice_line}; nenhum outro módulo as
 * acessa.
 *
 * <p>Não calcula juros, multa, tarifa nem qualquer encargo: limitação explícita
 * desta versão.
 *
 * <p>API publicada: o evento {@code InvoiceClosed} e seu contrato de transporte
 * {@code InvoiceClosedV1Payload}, ambos no pacote raiz. Usa só a API pública do
 * {@code account} (a porta {@code AccountBilling}).
 * {@code shared} é declarado porque o Spring Modulith exige listar também
 * módulos abertos quando a lista é explícita.
 */
@ApplicationModule(displayName = "Billing", allowedDependencies = {"account", "shared"})
package com.eriksonwilliam.revolvingcredit.billing;

import org.springframework.modulith.ApplicationModule;
