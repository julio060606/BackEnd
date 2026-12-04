package com.chasquifly.client.brevo;

import com.chasquifly.config.BrevoConfig;
import com.chasquifly.exception.BadRequestException;
import com.chasquifly.model.OtpPurpose;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * Servicio de envío de correos transaccionales mediante la API HTTP v3 de Brevo.
 * Soporta envío real por HTTPS (puerto 443, compatible con Render Free) y modo consola para desarrollo/pruebas.
 */
@Service
@Slf4j
public class BrevoEmailService {

    private final BrevoConfig brevoConfig;
    private final RestClient restClient;

    @Autowired
    public BrevoEmailService(BrevoConfig brevoConfig) {
        this.brevoConfig = brevoConfig;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(brevoConfig.getConnectTimeoutMs());
        requestFactory.setReadTimeout(brevoConfig.getReadTimeoutMs());

        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    public BrevoEmailService(BrevoConfig brevoConfig, RestClient restClient) {
        this.brevoConfig = brevoConfig;
        this.restClient = restClient;
    }

    public void sendOtpEmail(String recipientEmail, String recipientName, String otpCode, OtpPurpose purpose, int expirationMinutes) {
        if (!brevoConfig.isUsable()) {
            log.info("[BREVO SIMULADO / DEV] Código OTP ({}) para {}: {} (válido {} min)",
                    purpose, recipientEmail, otpCode, expirationMinutes);
            return;
        }

        String subject = purpose == OtpPurpose.LOGIN_2FA
                ? "ChasquiFly - Tu código de verificación de inicio de sesión: " + otpCode
                : "ChasquiFly - Código para restablecer tu contraseña: " + otpCode;

        String actionDescription = purpose == OtpPurpose.LOGIN_2FA
                ? "completar tu inicio de sesión seguro (2FA)"
                : "restablecer la contraseña de tu cuenta";

        String safeName = (recipientName != null && !recipientName.isBlank()) ? recipientName : "viajero";

        String htmlContent = """
                <div style="font-family: Arial, sans-serif; max-width: 520px; margin: 0 auto; padding: 24px; border: 1px solid #e2e8f0; border-radius: 12px; background-color: #ffffff;">
                  <h2 style="color: #0f172a; margin-top: 0;">✈️ ChasquiFly Seguridad</h2>
                  <p style="color: #334155; font-size: 15px;">Hola <strong>%s</strong>,</p>
                  <p style="color: #334155; font-size: 15px;">Usa el siguiente código de verificación para %s:</p>
                  <div style="margin: 24px 0; padding: 16px; text-align: center; background-color: #f1f5f9; border-radius: 8px; letter-spacing: 6px; font-size: 28px; font-weight: bold; color: #0284c7;">
                    %s
                  </div>
                  <p style="color: #64748b; font-size: 13px;">Este código expira en <strong>%d minutos</strong> y es de un solo uso. Si no solicitaste esta acción, ignora este mensaje.</p>
                </div>
                """.formatted(safeName, actionDescription, otpCode, expirationMinutes);

        Map<String, Object> payload = Map.of(
                "sender", Map.of(
                        "name", brevoConfig.getSenderName(),
                        "email", brevoConfig.getSenderEmail()
                ),
                "to", List.of(Map.of(
                        "email", recipientEmail,
                        "name", safeName
                )),
                "subject", subject,
                "htmlContent", htmlContent
        );

        try {
            restClient.post()
                    .uri(brevoConfig.getBaseUrl() + "/v3/smtp/email")
                    .header("api-key", brevoConfig.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();

            log.info("Correo OTP ({}) enviado exitosamente vía Brevo a {}", purpose, recipientEmail);
        } catch (Exception ex) {
            log.error("Error al enviar correo OTP vía Brevo a {}: {}", recipientEmail, ex.getMessage());
            throw new BadRequestException("No se pudo enviar el código de verificación por correo. Verifique la configuración de Brevo.");
        }
    }
}
