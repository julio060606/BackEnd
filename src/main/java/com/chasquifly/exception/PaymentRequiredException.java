package com.chasquifly.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Excepción de negocio lanzada cuando un usuario intenta acceder al seguimiento personalizado
 * o alertas en tiempo real de un vuelo sin haber completado el pago requerido ($5.00 USD).
 */
@ResponseStatus(HttpStatus.PAYMENT_REQUIRED)
public class PaymentRequiredException extends RuntimeException {

    public PaymentRequiredException(String message) {
        super(message);
    }
}
