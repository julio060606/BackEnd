package com.chasquifly.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * Propiedades externalizadas para la integración con Brevo Transactional Email API v3.
 */
@Configuration
@ConfigurationProperties(prefix = "app.brevo")
@Getter
@Setter
public class BrevoConfig {

    private boolean enabled = true;
    private String apiKey = "";
    private String senderEmail = "";
    private String senderName = "ChasquiFly";
    private String baseUrl = "https://api.brevo.com";
    private int connectTimeoutMs = 4000;
    private int readTimeoutMs = 8000;

    public boolean isUsable() {
        return enabled && StringUtils.hasText(apiKey) && StringUtils.hasText(senderEmail);
    }
}
