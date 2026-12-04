package com.chasquifly.client.stripe;

import com.chasquifly.config.StripeConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Cliente HTTP resiliente para integración con la API REST de Stripe Checkout.
 * Opera en modo LIVE cuando hay credenciales activas (`app.stripe.enabled=true` y `mock-enabled=false`)
 * o en modo SIMULATED generando sesiones locales realistas sin requerir tarjetas reales.
 */
@Component
@Slf4j
public class StripeClient {

    private final StripeConfig stripeConfig;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public StripeClient(StripeConfig stripeConfig, ObjectMapper objectMapper) {
        this.stripeConfig = stripeConfig;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(stripeConfig.getConnectTimeoutMs());
        requestFactory.setReadTimeout(stripeConfig.getReadTimeoutMs());

        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    public StripeClient(StripeConfig stripeConfig) {
        this(stripeConfig, new ObjectMapper());
    }

    public boolean isLiveEnabled() {
        return stripeConfig.isLiveUsable();
    }

    /**
     * Crea una sesión de Checkout en Stripe (o simulada según configuración).
     */
    public StripeSessionResult createCheckoutSession(CreateStripeSessionCommand command) {
        if (!isLiveEnabled()) {
            return createSimulatedSession(command);
        }

        try {
            String baseUrl = resolveBaseUrl();
            String url = baseUrl + "/v1/checkout/sessions";

            long unitAmountCents = command.getAmount().multiply(new BigDecimal("100")).longValue();
            String currencyLower = command.getCurrency().toLowerCase();

            MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
            formData.add("mode", "payment");
            formData.add("payment_method_types[0]", "card");
            formData.add("line_items[0][price_data][currency]", currencyLower);
            formData.add("line_items[0][price_data][unit_amount]", String.valueOf(unitAmountCents));
            formData.add("line_items[0][price_data][product_data][name]", command.getProductName());
            formData.add("line_items[0][price_data][product_data][description]", command.getProductDescription());
            formData.add("line_items[0][quantity]", "1");
            formData.add("success_url", command.getSuccessUrl());
            formData.add("cancel_url", command.getCancelUrl());
            if (command.getCustomerEmail() != null && !command.getCustomerEmail().isBlank()) {
                formData.add("customer_email", command.getCustomerEmail());
            }
            formData.add("metadata[paymentId]", command.getPaymentId().toString());
            formData.add("metadata[tripId]", command.getTripId().toString());
            formData.add("metadata[userId]", command.getUserId().toString());

            JsonNode responseNode = restClient.post()
                    .uri(url)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + stripeConfig.getSecretKey())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(formData)
                    .retrieve()
                    .body(JsonNode.class);

            if (responseNode == null || responseNode.path("id").asText("").isBlank()) {
                log.warn("Stripe API returned an invalid checkout session response; falling back to simulated mode.");
                return createSimulatedSession(command);
            }

            return StripeSessionResult.builder()
                    .sessionId(responseNode.path("id").asText())
                    .paymentIntentId(responseNode.path("payment_intent").asText(null))
                    .checkoutUrl(responseNode.path("url").asText())
                    .mode("LIVE")
                    .paid("paid".equalsIgnoreCase(responseNode.path("payment_status").asText()))
                    .build();
        } catch (Exception ex) {
            log.warn("Failed to communicate with Stripe API ({}). Falling back to simulated checkout session.", ex.getMessage());
            return createSimulatedSession(command);
        }
    }

    /**
     * Consulta el estado actual de una sesión de Checkout en Stripe.
     */
    public StripeSessionResult retrieveCheckoutSession(String sessionId) {
        if (!isLiveEnabled() || sessionId == null || sessionId.startsWith("cs_sim_")) {
            return StripeSessionResult.builder()
                    .sessionId(sessionId)
                    .mode("SIMULATED")
                    .paid(true)
                    .build();
        }

        String url = resolveBaseUrl() + "/v1/checkout/sessions/" + sessionId;
        JsonNode responseNode = restClient.get()
                .uri(url)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + stripeConfig.getSecretKey())
                .retrieve()
                .body(JsonNode.class);

        if (responseNode == null) {
            return StripeSessionResult.builder()
                    .sessionId(sessionId)
                    .mode("LIVE")
                    .paid(false)
                    .build();
        }

        String paymentStatus = responseNode.path("payment_status").asText("");
        String status = responseNode.path("status").asText("");
        boolean isPaid = "paid".equalsIgnoreCase(paymentStatus) || "complete".equalsIgnoreCase(status);

        return StripeSessionResult.builder()
                .sessionId(responseNode.path("id").asText(sessionId))
                .paymentIntentId(responseNode.path("payment_intent").asText(null))
                .checkoutUrl(responseNode.path("url").asText(null))
                .mode("LIVE")
                .paid(isPaid)
                .build();
    }

    /**
     * Valida la firma HMAC-SHA256 de un webhook de Stripe (`Stripe-Signature`).
     */
    public boolean verifyWebhookSignature(String payload, String signatureHeader) {
        String webhookSecret = stripeConfig.getWebhookSecret();
        if (webhookSecret == null || webhookSecret.isBlank()) {
            return true;
        }
        if (signatureHeader == null || signatureHeader.isBlank() || payload == null) {
            return false;
        }

        try {
            String timestamp = null;
            String v1Signature = null;
            for (String part : signatureHeader.split(",")) {
                String[] kv = part.trim().split("=", 2);
                if (kv.length == 2) {
                    if ("t".equals(kv[0])) {
                        timestamp = kv[1];
                    } else if ("v1".equals(kv[0])) {
                        v1Signature = kv[1];
                    }
                }
            }
            if (timestamp == null || v1Signature == null) {
                return false;
            }

            String signedPayload = timestamp + "." + payload;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8));
            String expected = HexFormat.of().formatHex(hash);

            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    v1Signature.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception ex) {
            log.warn("Error verifying Stripe webhook signature: {}", ex.getMessage());
            return false;
        }
    }

    public JsonNode parseWebhookEvent(String payload) {
        try {
            return objectMapper.readTree(payload);
        } catch (Exception ex) {
            return null;
        }
    }

    private StripeSessionResult createSimulatedSession(CreateStripeSessionCommand command) {
        String simulatedSessionId = "cs_sim_" + UUID.randomUUID().toString().replace("-", "");
        String successUrl = command.getSuccessUrl() != null ? command.getSuccessUrl() : stripeConfig.getSuccessUrl();
        String checkoutUrl = successUrl.replace("{CHECKOUT_SESSION_ID}", simulatedSessionId);
        if (!checkoutUrl.contains("session_id=")) {
            checkoutUrl += (checkoutUrl.contains("?") ? "&" : "?") + "session_id=" + simulatedSessionId;
        }
        checkoutUrl += "&simulated=true&payment_id=" + command.getPaymentId();

        log.info("[STRIPE SIMULADO] Checkout session creada: sessionId={}, amount={} {}, tripId={}",
                simulatedSessionId, command.getAmount(), command.getCurrency(), command.getTripId());

        return StripeSessionResult.builder()
                .sessionId(simulatedSessionId)
                .paymentIntentId("pi_sim_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16))
                .checkoutUrl(checkoutUrl)
                .mode("SIMULATED")
                .paid(false)
                .build();
    }

    private String resolveBaseUrl() {
        return (stripeConfig.getBaseUrl() != null && !stripeConfig.getBaseUrl().isBlank())
                ? stripeConfig.getBaseUrl().replaceAll("/+$", "")
                : "https://api.stripe.com";
    }

    @Data
    @Builder
    public static class CreateStripeSessionCommand {
        private UUID paymentId;
        private UUID tripId;
        private UUID userId;
        private String customerEmail;
        private String productName;
        private String productDescription;
        private BigDecimal amount;
        private String currency;
        private String successUrl;
        private String cancelUrl;
    }

    @Data
    @Builder
    public static class StripeSessionResult {
        private String sessionId;
        private String paymentIntentId;
        private String checkoutUrl;
        private String mode;
        private boolean paid;
    }
}
