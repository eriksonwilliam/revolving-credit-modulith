/**
 * Módulo Notification.
 *
 * <p>Reage a {@code CreditLimitApproved} e {@code PaymentApplied} como eventos
 * Modulith internos, e a {@code InvoiceClosed} pelo grupo Kafka
 * {@code notification}. Grava um registro auditável por notificação,
 * idempotente por tipo e id de origem. Não tem regra de negócio e usa só os
 * contratos públicos recebidos.
 *
 * <p>Sem envio real de e-mail, SMS ou push e sem dados pessoais no registro:
 * limitação explícita desta versão. É dono da tabela {@code notification}.
 *
 * <p>Não publica API. Só o adapter de entrada em {@code infrastructure} conhece
 * os eventos dos outros módulos. {@code shared} é declarado porque o Spring
 * Modulith exige listar também módulos abertos quando a lista é explícita.
 */
@ApplicationModule(displayName = "Notification",
        allowedDependencies = {"creditline", "billing", "payment", "shared"})
package com.eriksonwilliam.revolvingcredit.notification;

import org.springframework.modulith.ApplicationModule;
