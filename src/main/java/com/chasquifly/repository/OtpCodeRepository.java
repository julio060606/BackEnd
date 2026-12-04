package com.chasquifly.repository;

import com.chasquifly.model.OtpCode;
import com.chasquifly.model.OtpPurpose;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface OtpCodeRepository extends JpaRepository<OtpCode, UUID> {

    Optional<OtpCode> findFirstByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(UUID userId, OtpPurpose purpose);

    @Modifying
    @Query("UPDATE OtpCode o SET o.used = true WHERE o.user.id = :userId AND o.purpose = :purpose AND o.used = false")
    void invalidateActiveCodes(@Param("userId") UUID userId, @Param("purpose") OtpPurpose purpose);
}
