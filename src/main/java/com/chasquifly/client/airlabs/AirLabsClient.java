package com.chasquifly.client.airlabs;

import com.chasquifly.config.AirLabsConfig;
import com.chasquifly.dto.airport.AirlineDto;
import com.chasquifly.dto.airport.AirportDto;
import com.chasquifly.dto.flight.FlightResponseDto;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Cliente HTTP resiliente para integración en tiempo real con AirLabs API v9 (Live Tracker y FIDS).
 * <p>
 * Implementa caché en memoria con TTL, tope diario de presupuesto (Budget Guard) y degradación
 * elegante (Graceful Degradation): ante errores de red o cuota agotada nunca propaga HTTP 500.
 */
@Component
@Slf4j
public class AirLabsClient {

    private static final DateTimeFormatter AIRLABS_DT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final ZoneOffset PERU_OFFSET = ZoneOffset.ofHours(-5);

    private static final Map<String, String> AIRLINE_NAMES = Map.ofEntries(
            Map.entry("LA", "LATAM Airlines"),
            Map.entry("LP", "LATAM Airlines Peru"),
            Map.entry("H2", "SKY Airline"),
            Map.entry("H8", "SKY Airline Peru"),
            Map.entry("JA", "JetSMART"),
            Map.entry("JZ", "JetSMART Peru"),
            Map.entry("AV", "Avianca"),
            Map.entry("CM", "Copa Airlines"),
            Map.entry("AA", "American Airlines"),
            Map.entry("DL", "Delta Air Lines"),
            Map.entry("UA", "United Airlines"),
            Map.entry("IB", "Iberia"),
            Map.entry("UX", "Air Europa"),
            Map.entry("KL", "KLM"),
            Map.entry("AF", "Air France"),
            Map.entry("AM", "Aeroméxico"),
            Map.entry("AR", "Aerolíneas Argentinas"),
            Map.entry("B6", "JetBlue"),
            Map.entry("NK", "Spirit Airlines"),
            Map.entry("G3", "GOL Linhas Aéreas"),
            Map.entry("2I", "Star Peru"),
            Map.entry("P9", "Peruvian Airlines")
    );

    private static final Map<String, String[]> AIRPORT_META = Map.ofEntries(
            Map.entry("LIM", new String[]{"Aeropuerto Internacional Jorge Chávez", "Lima", "Perú"}),
            Map.entry("CUZ", new String[]{"Aeropuerto Internacional Alejandro Velasco Astete", "Cusco", "Perú"}),
            Map.entry("AQP", new String[]{"Aeropuerto Internacional Rodríguez Ballón", "Arequipa", "Perú"}),
            Map.entry("PIU", new String[]{"Aeropuerto Internacional Cap. FAP Guillermo Concha Iberico", "Piura", "Perú"}),
            Map.entry("TRU", new String[]{"Aeropuerto Internacional Cap. FAP Carlos Martínez de Pinillos", "Trujillo", "Perú"}),
            Map.entry("IQT", new String[]{"Aeropuerto Internacional Crnl. FAP Francisco Secada Vignetta", "Iquitos", "Perú"}),
            Map.entry("TPP", new String[]{"Aeropuerto Cadete FAP Guillermo del Castillo Paredes", "Tarapoto", "Perú"}),
            Map.entry("JUL", new String[]{"Aeropuerto Internacional Inca Manco Cápac", "Juliaca", "Perú"}),
            Map.entry("TCQ", new String[]{"Aeropuerto Internacional Crnl. FAP Carlos Ciriani Santa Rosa", "Tacna", "Perú"}),
            Map.entry("CIX", new String[]{"Aeropuerto Internacional Cap. FAP José A. Quiñones", "Chiclayo", "Perú"}),
            Map.entry("PCL", new String[]{"Aeropuerto Internacional Cap. FAP David Abensur Rengifo", "Pucallpa", "Perú"}),
            Map.entry("PEM", new String[]{"Aeropuerto Internacional Padre Aldamiz", "Puerto Maldonado", "Perú"}),
            Map.entry("CJA", new String[]{"Aeropuerto Mayor General FAP Armando Revoredo Iglesias", "Cajamarca", "Perú"}),
            Map.entry("AYP", new String[]{"Aeropuerto Crnl. FAP Alfredo Mendívil Duarte", "Ayacucho", "Perú"}),
            Map.entry("SCL", new String[]{"Aeropuerto Internacional Arturo Merino Benítez", "Santiago", "Chile"}),
            Map.entry("BOG", new String[]{"Aeropuerto Internacional El Dorado", "Bogotá", "Colombia"}),
            Map.entry("MIA", new String[]{"Miami International Airport", "Miami", "Estados Unidos"}),
            Map.entry("MAD", new String[]{"Aeropuerto Adolfo Suárez Madrid-Barajas", "Madrid", "España"}),
            Map.entry("PTY", new String[]{"Aeropuerto Internacional de Tocumen", "Ciudad de Panamá", "Panamá"}),
            Map.entry("GRU", new String[]{"Aeropuerto Internacional de São Paulo-Guarulhos", "São Paulo", "Brasil"}),
            Map.entry("EZE", new String[]{"Aeropuerto Internacional Ministro Pistarini", "Buenos Aires", "Argentina"}),
            Map.entry("MEX", new String[]{"Aeropuerto Internacional Benito Juárez", "Ciudad de México", "México"})
    );

    private final AirLabsConfig config;
    private final RestClient restClient;

    private final Map<String, CacheEntry<Optional<FlightResponseDto>>> trackCache = new ConcurrentHashMap<>();
    private final Map<String, CacheEntry<List<FlightResponseDto>>> boardCache = new ConcurrentHashMap<>();

    private volatile LocalDate budgetDate = LocalDate.now(ZoneOffset.UTC);
    private final AtomicInteger dailyRequests = new AtomicInteger(0);

    @Autowired
    public AirLabsClient(AirLabsConfig config) {
        this.config = config;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(config.getConnectTimeoutMs());
        requestFactory.setReadTimeout(config.getReadTimeoutMs());
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    public boolean isLiveEnabled() {
        return config.isUsable();
    }

    /**
     * Rastrea un vuelo real por código IATA comercial (ej. {@code LP2127}, {@code LA2127}).
     * Utiliza caché TTL de {@code trackCacheMinutes} y respeta el límite diario configurado.
     */
    public Optional<FlightResponseDto> trackFlight(String flightNumber) {
        if (!config.isUsable() || flightNumber == null || flightNumber.isBlank()) {
            return Optional.empty();
        }

        String normalizedCode = flightNumber.trim().toUpperCase().replaceAll("\\s+", "");
        CacheEntry<Optional<FlightResponseDto>> cached = trackCache.get(normalizedCode);
        if (cached != null && !cached.isExpired()) {
            log.debug("AirLabs track cache HIT for {}", normalizedCode);
            return cached.value;
        }

        if (!tryConsumeDailyBudget()) {
            log.warn("AirLabs daily request cap ({}) reached. Skipping live track for {}.",
                    config.getMaxDailyRequests(), normalizedCode);
            return Optional.empty();
        }

        try {
            String url = UriComponentsBuilder.fromHttpUrl(cleanBaseUrl() + "/flight")
                    .queryParam("flight_iata", normalizedCode)
                    .queryParam("api_key", config.getApiKey())
                    .toUriString();

            log.info("Querying AirLabs live flight status for {}", normalizedCode);
            JsonNode root = restClient.get()
                    .uri(url)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);

            if (root == null || root.has("error") || !root.has("response") || root.path("response").isNull()) {
                log.info("AirLabs returned no live data for flight {}", normalizedCode);
                Optional<FlightResponseDto> empty = Optional.empty();
                cacheTrack(normalizedCode, empty);
                return empty;
            }

            FlightResponseDto mapped = mapNodeToFlightDto(root.path("response"), "DEPARTURES");
            Optional<FlightResponseDto> result = Optional.ofNullable(mapped);
            cacheTrack(normalizedCode, result);
            return result;
        } catch (Exception e) {
            log.warn("Error communicating with AirLabs API for flight {}: {}", normalizedCode, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Consulta el tablero FIDS real de salidas ({@code DEPARTURES}) o llegadas ({@code ARRIVALS})
     * para un aeropuerto IATA (ej. {@code LIM}, {@code CUZ}). Usa caché TTL de {@code boardCacheMinutes}.
     */
    public List<FlightResponseDto> getAirportBoard(String airportCode, String type) {
        if (!config.isUsable() || airportCode == null || airportCode.isBlank()) {
            return Collections.emptyList();
        }

        String normalizedAirport = airportCode.trim().toUpperCase();
        String normalizedType = "ARRIVALS".equalsIgnoreCase(type) ? "ARRIVALS" : "DEPARTURES";
        String cacheKey = normalizedAirport + ":" + normalizedType;

        CacheEntry<List<FlightResponseDto>> cached = boardCache.get(cacheKey);
        if (cached != null && !cached.isExpired()) {
            log.debug("AirLabs FIDS cache HIT for {}", cacheKey);
            return cached.value;
        }

        if (!tryConsumeDailyBudget()) {
            log.warn("AirLabs daily request cap ({}) reached. Skipping live FIDS board for {}.",
                    config.getMaxDailyRequests(), cacheKey);
            return Collections.emptyList();
        }

        try {
            String paramName = "ARRIVALS".equals(normalizedType) ? "arr_iata" : "dep_iata";
            String url = UriComponentsBuilder.fromHttpUrl(cleanBaseUrl() + "/schedules")
                    .queryParam(paramName, normalizedAirport)
                    .queryParam("api_key", config.getApiKey())
                    .toUriString();

            log.info("Querying AirLabs live FIDS {} for airport {}", normalizedType, normalizedAirport);
            JsonNode root = restClient.get()
                    .uri(url)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);

            if (root == null || root.has("error") || !root.path("response").isArray()) {
                log.warn("AirLabs returned empty or error FIDS response for {}", cacheKey);
                return Collections.emptyList();
            }

            // Deduplicar vuelos codeshare (misma ruta + hora de salida) priorizando aerolíneas operadoras
            Map<String, FlightResponseDto> deduplicated = new LinkedHashMap<>();
            int maxResults = config.getMaxBoardResults() > 0 ? config.getMaxBoardResults() : 20;

            for (JsonNode item : root.path("response")) {
                String flightIata = item.path("flight_iata").asText("");
                if (flightIata.isBlank()) {
                    continue;
                }
                // Evitar códigos compartidos duplicados cuando cs_flight_iata apunta al vuelo operador
                boolean isCodeshare = !item.path("cs_flight_iata").isMissingNode()
                        && !item.path("cs_flight_iata").isNull()
                        && !item.path("cs_flight_iata").asText("").isBlank();

                String routeKey = item.path("dep_iata").asText("") + "-"
                        + item.path("arr_iata").asText("") + "-"
                        + item.path("dep_time").asText("");

                FlightResponseDto dto = mapNodeToFlightDto(item, normalizedType);
                if (dto == null) {
                    continue;
                }

                if (!deduplicated.containsKey(routeKey) || !isCodeshare) {
                    deduplicated.put(routeKey, dto);
                }
                if (deduplicated.size() >= maxResults) {
                    break;
                }
            }

            List<FlightResponseDto> results = new ArrayList<>(deduplicated.values());
            cacheBoard(cacheKey, results);
            return results;
        } catch (Exception e) {
            log.warn("Error communicating with AirLabs FIDS API for {}: {}", cacheKey, e.getMessage());
            return Collections.emptyList();
        }
    }

    FlightResponseDto mapNodeToFlightDto(JsonNode node, String boardType) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }

        String flightNumber = textOrNull(node, "flight_iata");
        if (flightNumber == null) {
            flightNumber = textOrNull(node, "flight_icao");
        }
        if (flightNumber == null) {
            return null;
        }

        String airlineCode = textOrDefault(node, "airline_iata", flightNumber.length() >= 2 ? flightNumber.substring(0, 2) : "XX");
        String airlineName = textOrNull(node, "airline_name");
        if (airlineName == null) {
            airlineName = AIRLINE_NAMES.getOrDefault(airlineCode.toUpperCase(), airlineCode.toUpperCase() + " Airlines");
        }

        String depIata = textOrDefault(node, "dep_iata", "LIM").toUpperCase();
        String arrIata = textOrDefault(node, "arr_iata", "CUZ").toUpperCase();

        AirportDto origin = buildAirportDto(depIata, textOrNull(node, "dep_name"), textOrNull(node, "dep_city"), textOrNull(node, "dep_country"));
        AirportDto destination = buildAirportDto(arrIata, textOrNull(node, "arr_name"), textOrNull(node, "arr_city"), textOrNull(node, "arr_country"));

        OffsetDateTime departureTime = parseAirLabsDateTime(textOrNull(node, "dep_time_utc"), textOrNull(node, "dep_time"));
        OffsetDateTime arrivalTime = parseAirLabsDateTime(textOrNull(node, "arr_time_utc"), textOrNull(node, "arr_time"));

        int durationMinutes = node.path("duration").asInt(0);
        if (durationMinutes <= 0 && departureTime != null && arrivalTime != null) {
            durationMinutes = (int) Math.max(0, java.time.Duration.between(departureTime, arrivalTime).toMinutes());
        }

        String status = normalizeStatus(
                textOrDefault(node, "status", "scheduled"),
                node.path("delayed").asInt(0),
                node.path("dep_delayed").asInt(0)
        );

        boolean isArrivals = "ARRIVALS".equalsIgnoreCase(boardType);
        String gate = isArrivals
                ? firstNonBlank(textOrNull(node, "arr_gate"), textOrNull(node, "dep_gate"), "TBD")
                : firstNonBlank(textOrNull(node, "dep_gate"), textOrNull(node, "arr_gate"), "TBD");
        String terminal = isArrivals
                ? firstNonBlank(textOrNull(node, "arr_terminal"), textOrNull(node, "dep_terminal"), "T1")
                : firstNonBlank(textOrNull(node, "dep_terminal"), textOrNull(node, "arr_terminal"), "T1");

        String seed = flightNumber + "|" + depIata + "|" + arrIata + "|" + textOrDefault(node, "dep_time_utc", "live");
        UUID deterministicId = UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));

        return FlightResponseDto.builder()
                .flightId(deterministicId)
                .flightNumber(flightNumber.toUpperCase())
                .airline(AirlineDto.builder()
                        .iataCode(airlineCode.toUpperCase())
                        .name(airlineName)
                        .build())
                .origin(origin)
                .destination(destination)
                .departureTime(departureTime)
                .arrivalTime(arrivalTime)
                .durationMinutes(durationMinutes)
                .stopsCount(0)
                .basePrice(BigDecimal.ZERO)
                .currency("USD")
                .availableSeats(0)
                .status(status)
                .gate(gate)
                .terminal(terminal)
                .build();
    }

    private AirportDto buildAirportDto(String iata, String name, String city, String country) {
        String[] fallback = AIRPORT_META.get(iata);
        String resolvedName = name != null ? name : (fallback != null ? fallback[0] : "Aeropuerto " + iata);
        String resolvedCity = city != null ? city : (fallback != null ? fallback[1] : iata);
        String resolvedCountry = country != null ? country : (fallback != null ? fallback[2] : "Internacional");
        if ("PE".equalsIgnoreCase(resolvedCountry)) {
            resolvedCountry = "Perú";
        }
        return AirportDto.builder()
                .iataCode(iata)
                .name(resolvedName)
                .city(resolvedCity)
                .country(resolvedCountry)
                .timezone("America/Lima")
                .build();
    }

    String normalizeStatus(String rawStatus, int delayedMin, int depDelayedMin) {
        String s = rawStatus != null ? rawStatus.trim().toLowerCase() : "scheduled";
        if ("cancelled".equals(s) || "canceled".equals(s)) {
            return "CANCELLED";
        }
        if ("landed".equals(s)) {
            return "LANDED";
        }
        if (delayedMin > 0 || depDelayedMin > 0) {
            return "DELAYED";
        }
        if ("en-route".equals(s) || "active".equals(s)) {
            return "IN_FLIGHT";
        }
        if ("boarding".equals(s)) {
            return "BOARDING";
        }
        return "ON_TIME";
    }

    private OffsetDateTime parseAirLabsDateTime(String utcText, String localText) {
        if (utcText != null) {
            try {
                return LocalDateTime.parse(utcText.trim(), AIRLABS_DT_FORMAT).atOffset(ZoneOffset.UTC);
            } catch (Exception ignored) {
                // fallback below
            }
        }
        if (localText != null) {
            try {
                return LocalDateTime.parse(localText.trim(), AIRLABS_DT_FORMAT).atOffset(PERU_OFFSET);
            } catch (Exception ignored) {
                // ignore malformed timestamp
            }
        }
        return null;
    }

    private synchronized boolean tryConsumeDailyBudget() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!today.equals(budgetDate)) {
            budgetDate = today;
            dailyRequests.set(0);
        }
        int cap = config.getMaxDailyRequests() > 0 ? config.getMaxDailyRequests() : Integer.MAX_VALUE;
        if (dailyRequests.get() >= cap) {
            return false;
        }
        dailyRequests.incrementAndGet();
        return true;
    }

    int getDailyRequestCount() {
        return dailyRequests.get();
    }

    private void cacheTrack(String key, Optional<FlightResponseDto> value) {
        long ttlSeconds = Math.max(30L, config.getTrackCacheMinutes() * 60L);
        trackCache.put(key, new CacheEntry<>(value, Instant.now().plusSeconds(ttlSeconds)));
    }

    private void cacheBoard(String key, List<FlightResponseDto> value) {
        long ttlSeconds = Math.max(60L, config.getBoardCacheMinutes() * 60L);
        boardCache.put(key, new CacheEntry<>(value, Instant.now().plusSeconds(ttlSeconds)));
    }

    private String cleanBaseUrl() {
        String base = config.getBaseUrl();
        return (base != null && !base.isBlank()) ? base.replaceAll("/+$", "") : "https://airlabs.co/api/v9";
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode val = node.path(field);
        if (val.isMissingNode() || val.isNull()) {
            return null;
        }
        String text = val.asText("").trim();
        return text.isEmpty() ? null : text;
    }

    private String textOrDefault(JsonNode node, String field, String def) {
        String val = textOrNull(node, field);
        return val != null ? val : def;
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    private record CacheEntry<T>(T value, Instant expiresAt) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }
}
