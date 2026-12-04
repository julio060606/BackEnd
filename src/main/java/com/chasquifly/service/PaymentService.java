package com.chasquifly.service;

import com.chasquifly.dto.payment.CheckoutSessionResponseDto;
import com.chasquifly.dto.payment.ConfirmTrackingPaymentRequest;
import com.chasquifly.dto.payment.CreateTrackingCheckoutRequest;
import com.chasquifly.dto.payment.PaymentResponseDto;

import java.util.List;
import java.util.UUID;

public interface PaymentService {

    CheckoutSessionResponseDto createPersonalizedTrackingCheckout(UUID userId, CreateTrackingCheckoutRequest request);

    PaymentResponseDto confirmPersonalizedTrackingPayment(UUID userId, ConfirmTrackingPaymentRequest request);

    void handleStripeWebhook(String payload, String signatureHeader);

    List<PaymentResponseDto> getMyPayments(UUID userId);

    PaymentResponseDto getPaymentById(UUID userId, UUID paymentId);
}
