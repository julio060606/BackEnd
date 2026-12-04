package com.chasquifly.service.impl;

import com.chasquifly.client.duffel.DuffelService;
import com.chasquifly.client.duffel.dto.DuffelOfferResponse;
import com.chasquifly.client.duffel.dto.DuffelSearchRequest;
import com.chasquifly.dto.airport.AirlineDto;
import com.chasquifly.dto.airport.AirportDto;
import com.chasquifly.dto.flight.*;
import com.chasquifly.exception.ResourceNotFoundException;
import com.chasquifly.model.Airline;
import com.chasquifly.model.Airport;
import com.chasquifly.model.Flight;
import com.chasquifly.repository.AirlineRepository;
import com.chasquifly.repository.AirportRepository;
import com.chasquifly.repository.FlightRepository;
import com.chasquifly.service.FlightService;
import com.chasquifly.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
@Slf4j
public class FlightServiceImpl implements FlightService {

    private final FlightRepository flightRepository;
    private final AirportRepository airportRepository;
    private final AirlineRepository airlineRepository;
    private final DuffelService duffelService;

    private NotificationService notificationService;

    @Autowired(required = false)
    public void setNotificationService(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /** Caché ligera en memoria para resolver detalle y comparación de vuelos en vivo de Duffel. */
    private static final int MAX_LIVE_CACHE_SIZE = 500;
    private final Map<UUID, FlightResponseDto> liveDuffelOffersCache = new ConcurrentHashMap<>();

    @Override
    @Transactional(readOnly = true)
    public List<FlightResponseDto> searchFlights(FlightSearchCriteria criteria) {
        // 1. Si Duffel está habilitado en modo live (sin mocks) y se especificó ruta, consultar ofertas reales de Duffel
        if (duffelService != null && duffelService.isLiveEnabled()
                && criteria.getOrigin() != null && !criteria.getOrigin().isBlank()
                && criteria.getDestination() != null && !criteria.getDestination().isBlank()) {
            LocalDate searchDate = criteria.getDepartureDate() != null
                    ? criteria.getDepartureDate()
                    : LocalDate.now().plusDays(1);

            List<DuffelOfferResponse> liveOffers = duffelService.searchOffers(
                    DuffelSearchRequest.builder()
                            .origin(criteria.getOrigin().trim().toUpperCase())
                            .destination(criteria.getDestination().trim().toUpperCase())
                            .departureDate(searchDate)
                            .passengers(1)
                            .cabinClass("economy")
                            .build()
            );

            if (!liveOffers.isEmpty()) {
                log.info("Returning {} live flight offers directly from Duffel API for {} -> {}",
                        liveOffers.size(), criteria.getOrigin(), criteria.getDestination());
                List<FlightResponseDto> mappedOffers = liveOffers.stream()
                        .map(this::mapDuffelOfferToFlightDto)
                        .toList();

                if (liveDuffelOffersCache.size() >= MAX_LIVE_CACHE_SIZE) {
                    liveDuffelOffersCache.clear();
                }
                mappedOffers.forEach(dto -> liveDuffelOffersCache.put(dto.getFlightId(), dto));

                return mappedOffers.stream()
                        .filter(f -> criteria.getMaxPrice() == null
                                || (f.getBasePrice() != null && f.getBasePrice().compareTo(criteria.getMaxPrice()) <= 0))
                        .filter(f -> criteria.getMaxStops() == null
                                || (f.getStopsCount() != null && f.getStopsCount() <= criteria.getMaxStops()))
                        .toList();
            }
            log.warn("Duffel live API returned 0 offers for {} -> {}; falling back to local database.",
                    criteria.getOrigin(), criteria.getDestination());
        }

        OffsetDateTime startDate = null;
        OffsetDateTime endDate = null;

        // Normalizar fecha de salida al rango UTC completo del día
        if (criteria.getDepartureDate() != null) {
            startDate = criteria.getDepartureDate().atStartOfDay().atOffset(ZoneOffset.UTC);
            endDate = criteria.getDepartureDate().atTime(23, 59, 59).atOffset(ZoneOffset.UTC);
        }

        // Consulta en base de datos por origen, destino y rango de fechas
        List<Flight> flights = flightRepository.searchFlights(
                criteria.getOrigin(),
                criteria.getDestination(),
                startDate,
                endDate
        );

        // Búsqueda flexible: Si no hay vuelos en la fecha exacta, retornar los vuelos disponibles para esa ruta
        if (flights.isEmpty() && criteria.getOrigin() != null && criteria.getDestination() != null) {
            flights = flightRepository.searchFlights(
                    criteria.getOrigin(),
                    criteria.getDestination(),
                    null,
                    null
            );
        }

        // Filtros secundarios en memoria (precio, aerolínea y escalas) y mapeo a DTO
        return flights.stream()
                .filter(f -> criteria.getMaxPrice() == null || f.getBasePrice().compareTo(criteria.getMaxPrice()) <= 0)
                .filter(f -> criteria.getAirlineId() == null || f.getAirline().getId().equals(criteria.getAirlineId()))
                .filter(f -> criteria.getMaxStops() == null || f.getStopsCount() <= criteria.getMaxStops())
                .map(this::mapToFlightDto)
                .toList();
    }

    /**
     * Consulta un vuelo por su UUID o lanza ResourceNotFoundException si no existe.
     */
    @Override
    @Transactional(readOnly = true)
    public FlightResponseDto getFlightById(UUID flightId) {
        return flightRepository.findById(flightId)
                .map(this::mapToFlightDto)
                .orElseGet(() -> {
                    FlightResponseDto cachedDuffelFlight = liveDuffelOffersCache.get(flightId);
                    if (cachedDuffelFlight != null) {
                        return cachedDuffelFlight;
                    }
                    throw new ResourceNotFoundException("Vuelo no encontrado con ID: " + flightId);
                });
    }

    /**
     * Registra un nuevo vuelo validando previamente la existencia de la aerolínea y los aeropuertos.
     */
    @Override
    @Transactional
    public FlightResponseDto createFlight(CreateFlightDto dto) {
        Airline airline = airlineRepository.findById(dto.getAirlineId())
                .orElseThrow(() -> new ResourceNotFoundException("Aerolínea no encontrada con ID: " + dto.getAirlineId()));

        Airport origin = airportRepository.findById(dto.getOriginAirportId())
                .orElseThrow(() -> new ResourceNotFoundException("Aeropuerto de origen no encontrado con ID: " + dto.getOriginAirportId()));

        Airport destination = airportRepository.findById(dto.getDestinationAirportId())
                .orElseThrow(() -> new ResourceNotFoundException("Aeropuerto de destino no encontrado con ID: " + dto.getDestinationAirportId()));

        Flight flight = Flight.builder()
                .flightNumber(dto.getFlightNumber())
                .airline(airline)
                .originAirport(origin)
                .destinationAirport(destination)
                .departureTime(dto.getDepartureTime())
                .arrivalTime(dto.getArrivalTime())
                .basePrice(dto.getBasePrice())
                .availableSeats(dto.getAvailableSeats() != null ? dto.getAvailableSeats() : 100)
                .stopsCount(dto.getStopsCount() != null ? dto.getStopsCount() : 0)
                .durationMinutes(dto.getDurationMinutes())
                .status(dto.getStatus() != null ? dto.getStatus() : "SCHEDULED")
                .gate(dto.getGate())
                .terminal(dto.getTerminal())
                .build();

        Flight savedFlight = flightRepository.save(flight);
        return mapToFlightDto(savedFlight);
    }

    /**
     * Actualiza los datos e itinerario de un vuelo existente por su UUID.
     */
    @Override
    @Transactional
    public FlightResponseDto updateFlight(UUID flightId, CreateFlightDto dto) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new ResourceNotFoundException("Vuelo no encontrado con ID: " + flightId));

        Airline airline = airlineRepository.findById(dto.getAirlineId())
                .orElseThrow(() -> new ResourceNotFoundException("Aerolínea no encontrada con ID: " + dto.getAirlineId()));

        Airport origin = airportRepository.findById(dto.getOriginAirportId())
                .orElseThrow(() -> new ResourceNotFoundException("Aeropuerto de origen no encontrado con ID: " + dto.getOriginAirportId()));

        Airport destination = airportRepository.findById(dto.getDestinationAirportId())
                .orElseThrow(() -> new ResourceNotFoundException("Aeropuerto de destino no encontrado con ID: " + dto.getDestinationAirportId()));

        String previousStatus = flight.getStatus();
        String previousGate = flight.getGate();
        String previousTerminal = flight.getTerminal();

        flight.setFlightNumber(dto.getFlightNumber());
        flight.setAirline(airline);
        flight.setOriginAirport(origin);
        flight.setDestinationAirport(destination);
        flight.setDepartureTime(dto.getDepartureTime());
        flight.setArrivalTime(dto.getArrivalTime());
        flight.setBasePrice(dto.getBasePrice());
        flight.setAvailableSeats(dto.getAvailableSeats());
        flight.setStopsCount(dto.getStopsCount());
        flight.setDurationMinutes(dto.getDurationMinutes());
        flight.setStatus(dto.getStatus());
        flight.setGate(dto.getGate());
        flight.setTerminal(dto.getTerminal());

        Flight updatedFlight = flightRepository.save(flight);
        if (notificationService != null) {
            notificationService.notifyFlightUpdated(updatedFlight, previousStatus, previousGate, previousTerminal);
        }
        return mapToFlightDto(updatedFlight);
    }

    /**
     * Elimina un vuelo del sistema verificando previamente su existencia en la base de datos.
     */
    @Override
    @Transactional
    public void deleteFlight(UUID flightId) {
        if (!flightRepository.existsById(flightId)) {
            throw new ResourceNotFoundException("Vuelo no encontrado con ID: " + flightId);
        }
        flightRepository.deleteById(flightId);
    }

    /**
     * Ejecuta el análisis comparativo multicriterio entre vuelos seleccionados (RF-06).
     * Identifica la opción más económica, la más rápida, el promedio y el ahorro neto en {@link BigDecimal}.
     */
    @Override
    @Transactional(readOnly = true)
    public FlightComparisonDto compareFlights(List<UUID> flightIds) {
        List<FlightResponseDto> dtos = new ArrayList<>(
                flightRepository.findAllById(flightIds).stream().map(this::mapToFlightDto).toList()
        );

        // Complementar con vuelos en vivo de Duffel almacenados en caché
        for (UUID id : flightIds) {
            boolean alreadyIncluded = dtos.stream().anyMatch(d -> id.equals(d.getFlightId()));
            if (!alreadyIncluded) {
                FlightResponseDto cached = liveDuffelOffersCache.get(id);
                if (cached != null) {
                    dtos.add(cached);
                }
            }
        }

        if (dtos.isEmpty()) {
            // Retornar estructura vacía segura cuando no existen coincidencias para los UUID solicitados
            return FlightComparisonDto.builder().flights(List.of()).build();
        }

        // Identificar el vuelo de menor tarifa base y el de menor duración total en minutos
        FlightResponseDto cheapest = dtos.stream()
                .filter(f -> f.getBasePrice() != null)
                .min(Comparator.comparing(FlightResponseDto::getBasePrice))
                .orElse(null);
        FlightResponseDto fastest = dtos.stream()
                .filter(f -> f.getDurationMinutes() != null)
                .min(Comparator.comparing(FlightResponseDto::getDurationMinutes))
                .orElse(null);

        // Calcular tarifa promedio exacta con BigDecimal y redondeo financiero HALF_UP a 2 decimales
        BigDecimal totalPrice = dtos.stream()
                .map(f -> f.getBasePrice() != null ? f.getBasePrice() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal averagePrice = totalPrice.divide(BigDecimal.valueOf(dtos.size()), 2, RoundingMode.HALF_UP);

        // Calcular brecha máxima de ahorro entre la tarifa más alta y la más económica
        BigDecimal maxPrice = dtos.stream()
                .map(f -> f.getBasePrice() != null ? f.getBasePrice() : BigDecimal.ZERO)
                .max(Comparator.naturalOrder())
                .orElse(BigDecimal.ZERO);
        BigDecimal minPrice = cheapest != null && cheapest.getBasePrice() != null ? cheapest.getBasePrice() : BigDecimal.ZERO;
        BigDecimal priceDifference = maxPrice.subtract(minPrice);

        return FlightComparisonDto.builder()
                .flights(dtos)
                .cheapestFlight(cheapest)
                .fastestFlight(fastest)
                .averagePrice(averagePrice)
                .priceDifference(priceDifference)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<FlightResponseDto> getPopularDestinations() {
        // Limitar a los primeros 6 vuelos disponibles para la sección de ofertas
        return flightRepository.findAll().stream()
                .filter(flight -> !flight.isExternalSnapshot())
                .limit(6)
                .map(this::mapToFlightDto)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public FlightResponseDto getAiRecommendation(String prompt) {
        // Seleccionar el vuelo más económico disponible como recomendación inteligente
        return flightRepository.findAll().stream()
                .filter(flight -> !flight.isExternalSnapshot())
                .min(Comparator.comparing(Flight::getBasePrice))
                .map(this::mapToFlightDto)
                .orElse(null);
    }

    // Mapear entidad Flight a su DTO de respuesta desacoplado
    private FlightResponseDto mapToFlightDto(Flight flight) {
        return FlightResponseDto.builder()
                .flightId(flight.getId())
                .flightNumber(flight.getFlightNumber())
                .airline(AirlineDto.builder()
                        .id(flight.getAirline().getId())
                        .iataCode(flight.getAirline().getIataCode())
                        .name(flight.getAirline().getName())
                        .logoUrl(flight.getAirline().getLogoUrl())
                        .build())
                .origin(AirportDto.builder()
                        .id(flight.getOriginAirport().getId())
                        .iataCode(flight.getOriginAirport().getIataCode())
                        .name(flight.getOriginAirport().getName())
                        .city(flight.getOriginAirport().getCity())
                        .country(flight.getOriginAirport().getCountry())
                        .timezone(flight.getOriginAirport().getTimezone())
                        .build())
                .destination(AirportDto.builder()
                        .id(flight.getDestinationAirport().getId())
                        .iataCode(flight.getDestinationAirport().getIataCode())
                        .name(flight.getDestinationAirport().getName())
                        .city(flight.getDestinationAirport().getCity())
                        .country(flight.getDestinationAirport().getCountry())
                        .timezone(flight.getDestinationAirport().getTimezone())
                        .build())
                .departureTime(flight.getDepartureTime())
                .arrivalTime(flight.getArrivalTime())
                .durationMinutes(flight.getDurationMinutes())
                .stopsCount(flight.getStopsCount())
                .basePrice(flight.getBasePrice())
                .currency(flight.getCurrency())
                .availableSeats(flight.getAvailableSeats())
                .status(flight.getStatus())
                .gate(flight.getGate())
                .terminal(flight.getTerminal())
                .build();
    }

    // Mapear oferta real de Duffel API al contrato estándar FlightResponseDto
    private FlightResponseDto mapDuffelOfferToFlightDto(DuffelOfferResponse offer) {
        UUID deterministicId = offer.getId() != null && !offer.getId().isBlank()
                ? UUID.nameUUIDFromBytes(offer.getId().getBytes(StandardCharsets.UTF_8))
                : UUID.randomUUID();

        OffsetDateTime departure = parseDuffelDateTime(offer.getDepartureTime());
        OffsetDateTime arrival = parseDuffelDateTime(offer.getArrivalTime());

        Integer durationMinutes = offer.getDurationMinutes();
        if (durationMinutes == null && departure != null && arrival != null) {
            durationMinutes = (int) Math.max(0, Duration.between(departure, arrival).toMinutes());
        }

        return FlightResponseDto.builder()
                .flightId(deterministicId)
                .flightNumber(offer.getFlightNumber())
                .airline(AirlineDto.builder()
                        .iataCode(offer.getAirlineCode())
                        .name(offer.getAirlineName() != null && !offer.getAirlineName().isBlank()
                                ? offer.getAirlineName()
                                : offer.getAirlineCode())
                        .logoUrl(offer.getAirlineLogoUrl())
                        .build())
                .origin(AirportDto.builder()
                        .iataCode(offer.getOrigin())
                        .name(offer.getOriginName() != null && !offer.getOriginName().isBlank()
                                ? offer.getOriginName()
                                : offer.getOrigin())
                        .city(offer.getOriginCity() != null && !offer.getOriginCity().isBlank()
                                ? offer.getOriginCity()
                                : offer.getOrigin())
                        .build())
                .destination(AirportDto.builder()
                        .iataCode(offer.getDestination())
                        .name(offer.getDestinationName() != null && !offer.getDestinationName().isBlank()
                                ? offer.getDestinationName()
                                : offer.getDestination())
                        .city(offer.getDestinationCity() != null && !offer.getDestinationCity().isBlank()
                                ? offer.getDestinationCity()
                                : offer.getDestination())
                        .build())
                .departureTime(departure)
                .arrivalTime(arrival)
                .durationMinutes(durationMinutes != null ? durationMinutes : 0)
                .stopsCount(offer.getStopsCount() != null ? offer.getStopsCount() : 0)
                .basePrice(offer.getTotalAmount() != null ? offer.getTotalAmount() : BigDecimal.ZERO)
                .currency(offer.getTotalCurrency() != null && !offer.getTotalCurrency().isBlank()
                        ? offer.getTotalCurrency()
                        : "USD")
                .availableSeats(9)
                .status("SCHEDULED")
                .build();
    }

    private OffsetDateTime parseDuffelDateTime(String isoDateTime) {
        if (isoDateTime == null || isoDateTime.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(isoDateTime);
        } catch (Exception ignored) {
            try {
                return LocalDateTime.parse(isoDateTime).atOffset(ZoneOffset.UTC);
            } catch (Exception ex) {
                return null;
            }
        }
    }
}
