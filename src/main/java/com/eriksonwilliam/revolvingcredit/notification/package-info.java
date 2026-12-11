/**
 * Módulo Notification.
 *
 * <p>Comunicação com o titular a partir de eventos publicados pelos demais módulos.
 *
 * <p>Nenhuma dependência de outro módulo é permitida até que uma fase a declare
 * explicitamente em {@code allowedDependencies}.
 */
@ApplicationModule(displayName = "Notification", allowedDependencies = {})
package com.eriksonwilliam.revolvingcredit.notification;

import org.springframework.modulith.ApplicationModule;
