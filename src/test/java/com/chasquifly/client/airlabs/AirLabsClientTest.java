package com.chasquifly.client.airlabs;

import com.chasquifly.config.AirLabsConfig;
import com.chasquifly.dto.flight.FlightResponseDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Suite de pruebas unitarias para la integración con AirLabs API v9 (Live Tracker y FIDS).
 * Garantiza 0 llamadas HTTP reales durante mvn test y certifica mapeo, presupuesto diario y resiliencia.
 */
class AirLabsClientTest {

    private AirLabsConfig config;
    private AirLabsClient client;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        config = new AirLabsConfig();
        client = new AirLabsClient(config);
    }

    @Test
    @DisplayName("AirLabsConfig: isUsable() retorna true solo cuando enabled=true y apiKey no está vacía")
    void testConfigIsUsable() {
        assertFalse(config.isUsable());

        config.setEnabled(true);
        assertFalse(config.isUsable());

        config.setApiKey("   ");
        assertFalse(config.isUsable());

        config.setApiKey("test-airlabs-key-123");
        assertTrue(config.isUsable());

        config.setEnabled(false);
        assertFalse(config.isUsable());
    }

    @Test
    @DisplayName("AirLabsClient: Cuando está deshabilitado retorna vacío sin realizar peticiones HTTP")
    void testDisabledReturnsEmptyWithoutHttp() {
        config.setEnabled(false);

        Optional<FlightResponseDto> tracked = client.trackFlight("LP2127");
        List<FlightResponseDto> board = client.getAirportBoard("LIM", "DEPARTURES");

        assertThat(tracked).isEmpty();
        assertThat(board).isEmpty();
        assertEquals(0, client.getDailyRequestCount());
    }

    @Test
    @DisplayName("AirLabsClient: Mapea correctamente el JSON real de AirLabs al contrato FlightResponseDto")
    void testMapRealAirLabsPayload() throws Exception {
        String sampleJson = """
                {
                  "airline_iata": "LP",
                  "airline_name": "LATAM Airlines Peru",
                  "flight_iata": "LP2127",
                  "dep_iata": "LIM",
                  "dep_name": "Jorge Chavez International Airport",
                  "dep_city": "Lima",
                  "dep_country": "PE",
                  "dep_gate": "C7",
                  "dep_terminal": null,
                  "dep_time_utc": "2026-12-04 12:20",
                  "arr_iata": "CUZ",
                  "arr_name": "Alejandro Velasco Astete International Airport",
                  "arr_city": "Cusco",
                  "arr_country": "PE",
                  "arr_terminal": "1",
                  "arr_time_utc": "2026-12-04 13:45",
                  "status": "landed",
                  "duration": 85,
                  "delayed": null
                }
                """;

        JsonNode node = objectMapper.readTree(sampleJson);
        FlightResponseDto dto = client.mapNodeToFlightDto(node, "DEPARTURES");

        assertNotNull(dto);
        assertNotNull(dto.getFlightId());
        assertEquals("LP2127", dto.getFlightNumber());
        assertEquals("LP", dto.getAirline().getIataCode());
        assertEquals("LATAM Airlines Peru", dto.getAirline().getName());
        assertEquals("LIM", dto.getOrigin().getIataCode());
        assertEquals("Lima", dto.getOrigin().getCity());
        assertEquals("Perú", dto.getOrigin().getCountry());
        assertEquals("CUZ", dto.getDestination().getIataCode());
        assertEquals("Cusco", dto.getDestination().getCity());
        assertEquals("C7", dto.getGate());
        assertEquals("1", dto.getTerminal());
        assertEquals(85, dto.getDurationMinutes());
        assertEquals("LANDED", dto.getStatus());
        assertNotNull(dto.getDepartureTime());
        assertNotNull(dto.getArrivalTime());
    }

    @Test
    @DisplayName("AirLabsClient: Normaliza estados reales de AirLabs a los códigos esperados por ChasquiFly")
    void testNormalizeStatus() {
        assertEquals("CANCELLED", client.normalizeStatus("cancelled", 0, 0));
        assertEquals("LANDED", client.normalizeStatus("landed", 0, 0));
        assertEquals("DELAYED", client.normalizeStatus("scheduled", 25, 0));
        assertEquals("DELAYED", client.normalizeStatus("en-route", 0, 15));
        assertEquals("IN_FLIGHT", client.normalizeStatus("en-route", 0, 0));
        assertEquals("ON_TIME", client.normalizeStatus("scheduled", 0, 0));
    }

    @Test
    @DisplayName("AirLabsClient: Respeta tope diario maxDailyRequests y degrada elegantemente sin lanzar 500")
    void testDailyBudgetGuardAndGracefulDegradation() {
        config.setEnabled(true);
        config.setApiKey("fake_key");
        config.setBaseUrl("http://localhost:/9999");
        config.setConnectTimeoutMs(100);
        config.setReadTimeoutMs(100);
        config.setMaxDailyRequests(1);

        AirLabsClient guardedClient = new AirLabsClient(config);

        assertDoesNotThrow(() -> {
            Optional<FlightResponseDto> first = guardedClient.trackFlight("LP2127");
            assertThat(first).isEmpty();
        });
        assertEquals(1, guardedClient.getDailyRequestCount());

        // Segunda llamada distinta debe ser bloqueada por el tope diario (maxDailyRequests=1)
        Optional<FlightResponseDto> second = guardedClient.trackFlight("LA2040");
        assertThat(second).isEmpty();
        assertEquals(1, guardedClient.getDailyRequestCount());
    }

    @Test
    @DisplayName("AirLabsService: Delega correctamente estado y consultas hacia AirLabsClient")
    void testServiceDelegation() {
        config.setEnabled(false);
        AirLabsService service = new AirLabsService(client);

        assertFalse(service.isLiveEnabled());
        assertThat(service.trackFlight("LP2127")).isEmpty();
        assertThat(service.getLiveBoard("LIM", "DEPARTURES")).isEmpty();
    }
}
