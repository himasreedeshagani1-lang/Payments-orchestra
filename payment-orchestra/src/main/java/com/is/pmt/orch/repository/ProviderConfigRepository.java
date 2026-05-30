package com.is.pmt.orch.repository;

import com.is.pmt.orch.model.enumeration.PaymentMethod;
import com.is.pmt.orch.model.entity.ProviderConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA Repository interface managing the database persistence of {@link ProviderConfig} entities.
 * Restores synchronous execution paths while providing dynamic routing lookups.
 */
@Repository
public interface ProviderConfigRepository extends JpaRepository<ProviderConfig, UUID> {

    /**
     * Synchronously retrieves the active provider routing configuration mapping for the given payment method.
     * Used by the routing engine to dynamically route payments to specific gateway providers.
     *
     * @param paymentMethod the payment method enum (CARD or UPI)
     * @return an {@link Optional} containing the matched active {@link ProviderConfig}, or empty if none matches
     */
    Optional<ProviderConfig> findByPaymentMethodAndIsActiveTrue(PaymentMethod paymentMethod);
}

