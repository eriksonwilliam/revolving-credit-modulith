package com.eriksonwilliam.revolvingcredit.purchase.application;

import java.util.UUID;

/** Resultado da autorização; replay aponta para a compra original. */
public record AuthorizePurchaseResult(UUID purchaseId, boolean replayed) {
}
