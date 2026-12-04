package com.chasquifly.client.airlabs;

import com.chasquifly.dto.flight.FlightResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Capa de servicio (Fachada) para operaciones de seguimiento de vuelos en tiempo real vía AirLabs API.
 */
@Service
@RequiredArgsConstructor
public class AirLabsService {

    private final AirLabsClient airLabsClient;

    public boolean isLiveEnabled() {
        return airLabsClient.isLiveEnabled();
    }

    public Optional<FlightResponseDto> trackFlight(String flightNumber) {
        return airLabsClient.trackFlight(flightNumber);
    }

    public List<FlightResponseDto> getLiveBoard(String airportCode, String type) {
        return airLabsClient.getAirportBoard(airportCode, type);
    }
}
