package com.chasquifly.controller;

import com.chasquifly.dto.common.ApiResponse;
import com.chasquifly.dto.payment.CheckoutSessionResponseDto;
import com.chasquifly.dto.payment.ConfirmTrackingPaymentRequest;
import com.chasquifly.dto.payment.CreateTrackingCheckoutRequest;
import com.chasquifly.dto.payment.PaymentResponseDto;
import com.chasquifly.security.UserPrincipal;
import com.chasquifly.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Controlador REST para gestionar pagos con pasarela Stripe (modo en vivo y simulado)
 * destinados a desbloquear el seguimiento personalizado en tiempo real ($5.00 USD).
 */
@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
@Tag(name = "6. Pagos y Seguimiento Premium", description = "Checkout Stripe (en vivo o simulado) para seguimiento personalizado de vuelos")
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping("/personalized-tracking/checkout")
    @SecurityRequirement(name = "BearerAuth")
    @Operation(
            summary = "Iniciar pago Stripe para seguimiento personalizado ($5.00 USD)",
            description = "Crea una sesión de pago en Stripe (live o simulada según configuración) para habilitar notificaciones en tiempo real al correo y celular registrados del usuario."
    )
    public ResponseEntity<ApiResponse<CheckoutSessionResponseDto>> createCheckout(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @Valid @RequestBody CreateTrackingCheckoutRequest request) {
        CheckoutSessionResponseDto session = paymentService.createPersonalizedTrackingCheckout(currentUser.getId(), request);
        return new ResponseEntity<>(
                ApiResponse.ok(session, "Sesión de pago generada. Completa el pago para activar tu seguimiento personalizado."),
                HttpStatus.CREATED
        );
    }

    @PostMapping("/personalized-tracking/confirm")
    @SecurityRequirement(name = "BearerAuth")
    @Operation(
            summary = "Confirmar pago y activar seguimiento personalizado",
            description = "Verifica la sesión en Stripe o ejecuta la confirmación del pago simulado. Desbloquea el seguimiento personalizado y envía la notificación inicial al correo y celular del usuario."
    )
    public ResponseEntity<ApiResponse<PaymentResponseDto>> confirmPayment(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @Valid @RequestBody ConfirmTrackingPaymentRequest request) {
        PaymentResponseDto confirmed = paymentService.confirmPersonalizedTrackingPayment(currentUser.getId(), request);
        return ResponseEntity.ok(ApiResponse.ok(confirmed, confirmed.getNotificationMessage()));
    }

    @GetMapping("/my-payments")
    @SecurityRequirement(name = "BearerAuth")
    @Operation(summary = "Historial de pagos del usuario", description = "Lista todas las transacciones de pago del usuario autenticado.")
    public ResponseEntity<List<PaymentResponseDto>> getMyPayments(@AuthenticationPrincipal UserPrincipal currentUser) {
        return ResponseEntity.ok(paymentService.getMyPayments(currentUser.getId()));
    }

    @GetMapping("/{paymentId}")
    @SecurityRequirement(name = "BearerAuth")
    @Operation(summary = "Consultar detalle de un pago", description = "Obtiene el estado actualizado de un pago específico.")
    public ResponseEntity<PaymentResponseDto> getPaymentById(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID paymentId) {
        return ResponseEntity.ok(paymentService.getPaymentById(currentUser.getId(), paymentId));
    }

    @PostMapping("/stripe/webhook")
    @Operation(
            summary = "Webhook oficial de Stripe",
            description = "Recibe eventos checkout.session.completed desde Stripe para activar el seguimiento de forma asíncrona."
    )
    public ResponseEntity<ApiResponse<Void>> handleStripeWebhook(
            @RequestBody String payload,
            @RequestHeader(value = "Stripe-Signature", required = false) String signatureHeader) {
        paymentService.handleStripeWebhook(payload, signatureHeader);
        return ResponseEntity.ok(ApiResponse.ok(null, "Webhook procesado"));
    }
}
