package com.chasquifly.service.impl;

import com.chasquifly.client.airlabs.AirLabsService;
import com.chasquifly.dto.flight.FlightResponseDto;
import com.chasquifly.exception.ResourceNotFoundException;
import com.chasquifly.model.Flight;
import com.chasquifly.repository.FlightRepository;
import com.chasquifly.service.FlightService;
import com.chasquifly.service.FlightStatusService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Implementación del servicio de estado operacional y tablero FIDS de ChasquiFly (RF-07, RF-08).
 * Prioriza datos en tiempo real desde {@link AirLabsService} cuando está habilitado,
 * manteniendo degradación elegante (fallback) hacia PostgreSQL.
 */
@Service
@Slf4j
public class FlightStatusServiceImpl implements FlightStatusService {

    private final FlightRepository flightRepository;
    private final FlightService flightService;
    private final AirLabsService airLabsService;

    @Autowired
    public FlightStatusServiceImpl(FlightRepository flightRepository,
                                   FlightService flightService,
                                   AirLabsService airLabsService) {
        this.flightRepository = flightRepository;
        this.flightService = flightService;
        this.airLabsService = airLabsService;
    }

    public FlightStatusServiceImpl(FlightRepository flightRepository, FlightService flightService) {
        this(flightRepository, flightService, null);
    }

    /**
     * Consulta las salidas ({@code DEPARTURES}) o llegadas ({@code ARRIVALS}) en vivo de un aeropuerto (RF-07).
     * Usa AirLabs API en vivo (con caché TTL) cuando está habilitado y hace fallback a PostgreSQL si no hay datos.
     */
    @Override
    @Transactional(readOnly = true)
    public List<FlightResponseDto> getLiveBoard(String airportCode, String type) {
        if (airLabsService != null && airLabsService.isLiveEnabled()) {
            List<FlightResponseDto> liveBoard = airLabsService.getLiveBoard(airportCode, type);
            if (!liveBoard.isEmpty()) {
                log.info("Returning {} live FIDS {} flights from AirLabs for {}", liveBoard.size(), type, airportCode);
                return liveBoard;
            }
            log.warn("AirLabs returned empty FIDS {} board for {}; falling back to local database.", type, airportCode);
        }

        List<Flight> flights;
        // Conmutación entre tablero de llegadas y salidas según parámetro operativo
        if ("ARRIVALS".equalsIgnoreCase(type)) {
            flights = flightRepository.findLiveArrivals(airportCode);
        } else {
            flights = flightRepository.findLiveDepartures(airportCode);
        }

        // Hidratar DTOs completos (aerolínea, origen, destino, puerta y terminal)
        return flights.stream()
                .map(f -> flightService.getFlightById(f.getId()))
                .toList();
    }

    /**
     * Rastrea un vuelo individual por número comercial (RF-08).
     * Consulta primero en tiempo real a AirLabs API (con caché TTL) y hace fallback a PostgreSQL.
     */
    @Override
    @Transactional(readOnly = true)
    public FlightResponseDto trackFlight(String flightNumber) {
        if (airLabsService != null && airLabsService.isLiveEnabled()) {
            Optional<FlightResponseDto> liveFlight = airLabsService.trackFlight(flightNumber);
            if (liveFlight.isPresent()) {
                log.info("Returning live flight status from AirLabs for {}", flightNumber);
                return liveFlight.get();
            }
            log.info("Flight {} not found in AirLabs live feed; falling back to local database.", flightNumber);
        }

        // Búsqueda indexada insensible a mayúsculas/minúsculas sobre el código comercial del vuelo
        Flight flight = flightRepository.findByFlightNumberIgnoreCase(flightNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Vuelo no encontrado con número: " + flightNumber));
        // Delegar reconstrucción del DTO para exponer gate, terminal y horarios locales
        return flightService.getFlightById(flight.getId());
    }
}
