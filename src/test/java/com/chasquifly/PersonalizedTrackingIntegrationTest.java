package com.chasquifly;

import com.chasquifly.client.duffel.DuffelService;
import com.chasquifly.client.duffel.dto.DuffelOfferResponse;
import com.chasquifly.model.Airline;
import com.chasquifly.model.Airport;
import com.chasquifly.model.Flight;
import com.chasquifly.repository.AirlineRepository;
import com.chasquifly.repository.AirportRepository;
import com.chasquifly.repository.FlightRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Prueba de integración end-to-end para el flujo completo de usuario autenticado:
 * registro/login -> guardar viaje -> bloqueo por falta de pago (402) -> checkout Stripe simulado ($5 USD) ->
 * confirmación y envío de alertas en tiempo real (correo + SMS) -> bandeja de notificaciones -> perfil.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PersonalizedTrackingIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AirlineRepository airlineRepository;

    @Autowired
    private AirportRepository airportRepository;

    @Autowired
    private FlightRepository flightRepository;

    @MockBean
    private DuffelService duffelService;

    private Flight seededFlight;

    @Test
    void savesDuffelOffersAndConfirmsSimulatedCheckoutInTheOwnersAccount() throws Exception {
        when(duffelService.isLiveEnabled()).thenReturn(true);
        when(duffelService.searchOffers(any())).thenReturn(List.of(externalOffer("IB3179"), externalOffer("IB3180")));
        JsonNode search = objectMapper.readTree(mockMvc.perform(get("/api/v1/flights/search")
                        .param("origin", "LIM").param("destination", "CUZ"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String saveId = search.get(0).path("flightId").asText();
        String checkoutId = search.get(1).path("flightId").asText();

        String owner = registerTraveler();
        String anotherTraveler = registerTraveler();
        String saveBody = "{\"flightId\":\"%s\"}".formatted(saveId);
        mockMvc.perform(post("/api/v1/trips").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content(saveBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.flight.flightId").value(saveId));
        mockMvc.perform(post("/api/v1/trips").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content(saveBody))
                .andExpect(status().isCreated());

        JsonNode checkout = objectMapper.readTree(mockMvc.perform(post("/api/v1/payments/personalized-tracking/checkout")
                        .header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flightId\":\"%s\"}".formatted(checkoutId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.mode").value("SIMULATED"))
                .andReturn().getResponse().getContentAsString()).path("data");
        mockMvc.perform(post("/api/v1/payments/personalized-tracking/confirm").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.createObjectNode().put("paymentId", checkout.path("paymentId").asText())
                                .put("simulateSuccess", true).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.personalizedTrackingActive").value(true));
        mockMvc.perform(get("/api/v1/trips").header("Authorization", owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].flight.flightId").value(checkoutId))
                .andExpect(jsonPath("$[0].personalizedTracking").value(true));
        mockMvc.perform(get("/api/v1/trips").header("Authorization", anotherTraveler))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    private DuffelOfferResponse externalOffer(String flightNumber) {
        return DuffelOfferResponse.builder()
                .id("off_" + UUID.randomUUID()).flightNumber(flightNumber).airlineCode("IB").airlineName("Iberia")
                .origin("LIM").destination("CUZ")
                .departureTime(OffsetDateTime.now().plusDays(2).toString())
                .arrivalTime(OffsetDateTime.now().plusDays(2).plusHours(1).toString())
                .totalAmount(new BigDecimal("51.31")).totalCurrency("PEN").build();
    }

    private String registerTraveler() throws Exception {
        String payload = """
                {"firstName":"Lucia","lastName":"Mendoza","email":"%s@chasquifly.com","password":"Password123!"}
                """.formatted(UUID.randomUUID());
        String response = mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(payload)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return "Bearer " + objectMapper.readTree(response).path("accessToken").asText();
    }

    @BeforeEach
    void setUpFlightCatalog() {
        Airline airline = airlineRepository.findByIataCodeIgnoreCase("LA")
                .orElseGet(() -> airlineRepository.save(Airline.builder()
                        .iataCode("LA")
                        .name("LATAM Airlines")
                        .build()));
        Airport origin = airportRepository.findByIataCodeIgnoreCase("LIM")
                .orElseGet(() -> airportRepository.save(Airport.builder()
                        .iataCode("LIM")
                        .name("Jorge Chávez")
                        .city("Lima")
                        .country("Perú")
                        .timezone("America/Lima")
                        .build()));
        Airport dest = airportRepository.findByIataCodeIgnoreCase("CUZ")
                .orElseGet(() -> airportRepository.save(Airport.builder()
                        .iataCode("CUZ")
                        .name("Velasco Astete")
                        .city("Cusco")
                        .country("Perú")
                        .timezone("America/Lima")
                        .build()));

        seededFlight = flightRepository.findByFlightNumberIgnoreCase("LA9999")
                .orElseGet(() -> flightRepository.save(Flight.builder()
                        .flightNumber("LA9999")
                        .airline(airline)
                        .originAirport(origin)
                        .destinationAirport(dest)
                        .departureTime(OffsetDateTime.now().plusDays(1))
                        .arrivalTime(OffsetDateTime.now().plusDays(1).plusMinutes(80))
                        .basePrice(new BigDecimal("69.00"))
                        .availableSeats(50)
                        .stopsCount(0)
                        .durationMinutes(80)
                        .status("SCHEDULED")
                        .gate("A14")
                        .terminal("T1")
                        .build()));
    }

    @Test
    @DisplayName("Flujo E2E: usuario logueado paga $5 USD vía Stripe simulado para desbloquear alertas en tiempo real")
    void fullPersonalizedTrackingPaymentAndNotificationFlow() throws Exception {
        // 1. Registrar usuario con correo y celular
        String email = "tracking.e2e." + System.currentTimeMillis() + "@chasquifly.com";
        String registerBody = """
                {
                  "firstName": "Lucia",
                  "lastName": "Mendoza",
                  "email": "%s",
                  "password": "Password123!",
                  "phone": "+51912345678"
                }
                """.formatted(email);

        MvcResult registerResult = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        String accessToken = objectMapper.readTree(registerResult.getResponse().getContentAsString())
                .path("accessToken").asText();

        // 2. Guardar un vuelo en Mis Viajes
        String createTripBody = """
                {
                  "flightId": "%s",
                  "bookingReference": "PNR-7788",
                  "notes": "Vuelo de prueba E2E"
                }
                """.formatted(seededFlight.getId());

        MvcResult tripResult = mockMvc.perform(post("/api/v1/trips")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createTripBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.personalizedTracking").value(false))
                .andExpect(jsonPath("$.data.trackingStatus").value("INACTIVE"))
                .andReturn();

        String tripId = objectMapper.readTree(tripResult.getResponse().getContentAsString())
                .path("data").path("tripId").asText();

        // 3. Intentar simular evento SIN haber pagado -> 402 Payment Required
        String simulateBody = """
                {
                  "eventType": "GATE_CHANGE",
                  "newGate": "B22",
                  "newTerminal": "T2"
                }
                """;

        mockMvc.perform(post("/api/v1/alerts/trips/{tripId}/simulate-event", tripId)
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateBody))
                .andExpect(status().isPaymentRequired());

        // 4. Iniciar checkout de Stripe simulado ($5.00 USD)
        String checkoutBody = """
                {
                  "tripId": "%s"
                }
                """.formatted(tripId);

        MvcResult checkoutResult = mockMvc.perform(post("/api/v1/payments/personalized-tracking/checkout")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.provider").value("STRIPE"))
                .andExpect(jsonPath("$.data.mode").value("SIMULATED"))
                .andExpect(jsonPath("$.data.amount").value(5.0))
                .andExpect(jsonPath("$.data.currency").value("USD"))
                .andExpect(jsonPath("$.data.registeredEmail").value(email))
                .andExpect(jsonPath("$.data.registeredPhone").value("+51912345678"))
                .andReturn();

        JsonNode checkoutData = objectMapper.readTree(checkoutResult.getResponse().getContentAsString()).path("data");
        String paymentId = checkoutData.path("paymentId").asText();
        String stripeSessionId = checkoutData.path("stripeSessionId").asText();

        // 5. Confirmar pago simulado -> activa tracking y envía alertas iniciales EMAIL + SMS
        String confirmBody = """
                {
                  "paymentId": "%s",
                  "stripeSessionId": "%s",
                  "simulateSuccess": true
                }
                """.formatted(paymentId, stripeSessionId);

        mockMvc.perform(post("/api/v1/payments/personalized-tracking/confirm")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PAID"))
                .andExpect(jsonPath("$.data.personalizedTrackingActive").value(true))
                .andExpect(jsonPath("$.data.initialAlerts", hasSize(2)))
                .andExpect(jsonPath("$.data.notificationMessage", containsString(email)))
                .andExpect(jsonPath("$.data.notificationMessage", containsString("+51912345678")));

        // 6. Simular evento en tiempo real ahora que está pagado -> 200 OK (EMAIL + SMS)
        mockMvc.perform(post("/api/v1/alerts/trips/{tripId}/simulate-event", tripId)
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)));

        // 7. Consultar bandeja de notificaciones y contador de no leídas (2 iniciales + 2 del evento = 4)
        mockMvc.perform(get("/api/v1/alerts/unread-count")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(4));

        // 8. Consultar perfil del usuario logueado
        mockMvc.perform(get("/api/v1/users/me")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.savedTripsCount").value(1))
                .andExpect(jsonPath("$.activeTrackedTripsCount").value(1))
                .andExpect(jsonPath("$.unreadAlertsCount").value(4));

        // 9. Marcar todas las alertas como leídas
        mockMvc.perform(patch("/api/v1/alerts/read-all")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/alerts/unread-count")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));

        // 10. Verificar que eliminar el viaje funciona limpiamente con cascade
        mockMvc.perform(delete("/api/v1/trips/{tripId}", tripId)
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk());
    }
}
