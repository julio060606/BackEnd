package com.chasquifly.repository;

import com.chasquifly.model.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    List<Payment> findByUserIdOrderByCreatedAtDesc(UUID userId);

    Optional<Payment> findByStripeSessionId(String stripeSessionId);

    Optional<Payment> findFirstByTripIdAndStatusOrderByCreatedAtDesc(UUID tripId, String status);

    Optional<Payment> findFirstByUserIdAndTripIdAndStatusOrderByCreatedAtDesc(UUID userId, UUID tripId, String status);
}
