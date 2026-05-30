package com.is.pmt.orch.repository;

import com.is.pmt.orch.constants.ErrorCodes;
import com.is.pmt.orch.exception.ResourceNotFoundException;
import com.is.pmt.orch.model.entity.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

import static com.is.pmt.orch.constants.ErrorMessages.INVALID_PAYMENT_TXN__NOT_FOUND;

/**
 * Spring Data JPA Repository interface managing the database persistence of {@link PaymentTransaction} entities.
 * Restores synchronous execution paths while providing standardized lookup default routines.
 */
@Repository
public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {

    /**
     * Synchronously locates a transaction in the database by its unique merchant transaction ID.
     * Used primarily as the secondary idempotency lookup fallback when Redis operations are unreachable.
     *
     * @param merchantTransactionId the client-supplied unique order/transaction reference
     * @return an {@link Optional} containing the matched {@link PaymentTransaction}, or empty if not found
     */
    Optional<PaymentTransaction> findByMerchantTransactionId(String merchantTransactionId);

    /**
     * Synchronously locates all payment transactions in the database matching a specific payment method.
     *
     * @param paymentMethod the payment method enum (CARD or UPI)
     * @return a {@link java.util.List} containing the matched {@link PaymentTransaction} records
     */
    java.util.List<PaymentTransaction> findByPaymentMethod(com.is.pmt.orch.model.enumeration.PaymentMethod paymentMethod);

    /**
     * Default helper method to synchronously retrieve a transaction by its UUID primary key.
     * Automatically raises a structured {@link ResourceNotFoundException} if the resource does not exist.
     *
     * @param paymentId the unique database UUID key of the payment transaction
     * @return the matched {@link PaymentTransaction} entity
     * @throws ResourceNotFoundException if no transaction is associated with the provided ID
     */
    default PaymentTransaction findByPaymentId(UUID paymentId) {
        return findById(paymentId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                String.format(INVALID_PAYMENT_TXN__NOT_FOUND, paymentId),
                                ErrorCodes.INVALID_PAYMENT_TXN__NOT_FOUND)
                );
    }
}
