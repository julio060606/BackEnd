package com.chasquifly.client.duffel.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DuffelOfferResponse {

    private String id;
    private String airlineCode;
    private String airlineName;
    private String airlineLogoUrl;
    private String flightNumber;
    private String origin;
    private String originName;
    private String originCity;
    private String destination;
    private String destinationName;
    private String destinationCity;
    private String departureTime;
    private String arrivalTime;
    private Integer durationMinutes;
    private Integer stopsCount;
    private BigDecimal totalAmount;
    private String totalCurrency;
}
