package com.chasquifly.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Configuración externalizada para la integración en tiempo real con AirLabs API (`app.airlabs.*`).
 * Controla habilitación, clave de acceso, tiempos de caché TTL y tope diario de consultas.
 */
@Configuration
@ConfigurationProperties(prefix = "app.airlabs")
@Getter
@Setter
public class AirLabsConfig {

    private boolean enabled = false;
    private String apiKey;
    private String baseUrl = "https://airlabs.co/api/v9";
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 15000;
    private int trackCacheMinutes = 5;
    private int boardCacheMinutes = 15;
    private int maxDailyRequests = 60;
    private int maxBoardResults = 20;

    /**
     * Verifica si la integración con AirLabs está activa y posee una clave válida.
     */
    public boolean isUsable() {
        return enabled && apiKey != null && !apiKey.trim().isEmpty();
    }
}
