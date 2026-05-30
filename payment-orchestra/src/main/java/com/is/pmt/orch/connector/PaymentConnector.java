package com.is.pmt.orch.connector;

import com.is.pmt.orch.model.enumeration.PaymentMethod;
import com.is.pmt.orch.model.entity.PaymentTransaction;
import com.is.pmt.orch.model.dto.ProviderResponseDto;

/**
 * Core interface defining downstream gateway connector operations.
 * Implemented by downstream provider adapters (e.g. ProviderA, ProviderB)
 * executing under standard synchronous thread-per-request models.
 */
public interface PaymentConnector {

    /**
     * Executes the payment transaction synchronously against the target downstream payment gateway.
     *
     * @param transaction the active payment transaction entity containing order metadata
     * @return a {@link ProviderResponseDto} representing the final transaction details returned by the provider
     * @throws Exception if a transient gateway timeout, socket failure, or connection error occurs
     */
    ProviderResponseDto execute(PaymentTransaction transaction) throws Exception;

    /**
     * Checks if this connector implementation is configured to support the given payment method.
     *
     * @param method the {@link PaymentMethod} (e.g. CARD, UPI)
     * @return true if the method is supported by this provider, false otherwise
     */
    boolean supports(PaymentMethod method);

    /**
     * Returns the unique public identifier name of this payment provider.
     *
     * @return the unique provider name (e.g., "PROVIDER_A", "PROVIDER_B")
     */
    String getProviderName();
}

