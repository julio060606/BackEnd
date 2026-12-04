package com.chasquifly.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;

/**
 * Configuración externalizada para la pasarela de pagos Stripe (`app.stripe.*`).
 * Soporta modo en vivo contra la API REST de Stripe y modo simulado para entornos de prueba o demo.
 */
@Configuration
@ConfigurationProperties(prefix = "app.stripe")
@Getter
@Setter
public class StripeConfig {

    private boolean enabled = false;
    private boolean mockEnabled = true;
    private String secretKey;
    private String publishableKey;
    private String webhookSecret;
    private String baseUrl = "https://api.stripe.com";
    private BigDecimal trackingPriceUsd = new BigDecimal("5.00");
    private String currency = "USD";
    private String successUrl = "http://localhost:5173/mis-vuelos?payment=success&session_id={CHECKOUT_SESSION_ID}";
    private String cancelUrl = "http://localhost:5173/mis-vuelos?payment=cancelled";
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 15000;

    /**
     * Indica si la integración real con Stripe está habilitada y cuenta con Secret Key válida.
     */
    public boolean isLiveUsable() {
        return enabled && !mockEnabled && secretKey != null && !secretKey.trim().isEmpty();
    }
}
