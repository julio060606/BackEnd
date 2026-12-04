package com.chasquifly.service.impl;

import com.chasquifly.dto.airport.AirlineDto;
import com.chasquifly.dto.airport.AirportDto;
import com.chasquifly.dto.flight.FlightResponseDto;
import com.chasquifly.exception.BadRequestException;
import com.chasquifly.exception.ResourceNotFoundException;
import com.chasquifly.model.Flight;
import com.chasquifly.repository.AirlineRepository;
import com.chasquifly.repository.AirportRepository;
import com.chasquifly.repository.FlightRepository;
import com.chasquifly.service.FlightService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TripFlightResolver {
    private final FlightRepository flights;
    private final FlightService flightService;
    private final AirlineRepository airlines;
    private final AirportRepository airports;
    private final JdbcTemplate jdbc;

    @Transactional
    public Flight resolve(UUID flightId) {
        return flights.findById(flightId).orElseGet(() -> storeExternalFlight(flightId));
    }

    private Flight storeExternalFlight(UUID flightId) {
        FlightResponseDto offer;
        try {
            offer = flightService.getFlightById(flightId);
        } catch (ResourceNotFoundException ignored) {
            throw new ResourceNotFoundException("Este vuelo ya no está disponible. Vuelve a buscarlo e inténtalo de nuevo.");
        }
        if (offer.getAirline() == null || offer.getOrigin() == null || offer.getDestination() == null
                || offer.getDepartureTime() == null || offer.getArrivalTime() == null
                || offer.getFlightNumber() == null || offer.getFlightNumber().isBlank()) {
            throw new BadRequestException("La oferta no tiene todos los datos necesarios para guardar el vuelo.");
        }

        int airlineId = airlineId(offer.getAirline());
        // Resolve airports in a consistent order for concurrent reservations on opposite routes.
        AirportDto origin = offer.getOrigin();
        AirportDto destination = offer.getDestination();
        boolean originFirst = iata(origin.getIataCode(), 3).compareTo(iata(destination.getIataCode(), 3)) <= 0;
        int first = airportId(originFirst ? origin : destination);
        int second = airportId(originFirst ? destination : origin);
        jdbc.update("""
                INSERT INTO flights (id, flight_number, airline_id, origin_airport_id, destination_airport_id,
                                     departure_time, arrival_time, base_price, available_seats, stops_count,
                                     duration_minutes, status, currency, external_snapshot)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SCHEDULED', ?, TRUE)
                ON CONFLICT DO NOTHING
                """, flightId, offer.getFlightNumber(), airlineId, originFirst ? first : second,
                originFirst ? second : first, offer.getDepartureTime(), offer.getArrivalTime(),
                offer.getBasePrice(), offer.getAvailableSeats(), offer.getStopsCount(),
                offer.getDurationMinutes(), iata(offer.getCurrency(), 3));
        return flights.findById(flightId).orElseThrow();
    }

    private int airlineId(AirlineDto airline) {
        String code = iata(airline.getIataCode(), 2);
        return airlines.findByIataCodeIgnoreCase(code).map(value -> value.getId()).orElseGet(() -> {
            jdbc.update("""
                    INSERT INTO airlines (iata_code, name) VALUES (?, ?)
                    ON CONFLICT DO NOTHING
                    """, code, text(airline.getName(), code, 100));
            return airlines.findByIataCodeIgnoreCase(code).orElseThrow().getId();
        });
    }

    private int airportId(AirportDto airport) {
        String code = iata(airport.getIataCode(), 3);
        return airports.findByIataCodeIgnoreCase(code).map(value -> value.getId()).orElseGet(() -> {
            jdbc.update("""
                    INSERT INTO airports (iata_code, name, city, country, timezone) VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT DO NOTHING
                    """, code, text(airport.getName(), code, 150), text(airport.getCity(), code, 100),
                    text(airport.getCountry(), "Sin especificar", 100), text(airport.getTimezone(), "UTC", 50));
            return airports.findByIataCodeIgnoreCase(code).orElseThrow().getId();
        });
    }

    private String iata(String value, int length) {
        if (value == null || !value.matches("[A-Za-z0-9]{" + length + "}")) {
            throw new BadRequestException("La oferta contiene un código de aerolínea, aeropuerto o moneda inválido.");
        }
        return value.toUpperCase(Locale.ROOT);
    }

    private String text(String value, String fallback, int limit) {
        if (value == null || value.isBlank()) return fallback;
        return value.substring(0, Math.min(value.length(), limit));
    }
}
