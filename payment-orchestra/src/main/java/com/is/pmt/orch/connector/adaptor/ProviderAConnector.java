package com.is.pmt.orch.connector.adaptor;

import com.is.pmt.orch.connector.PaymentConnector;
import com.is.pmt.orch.model.enumeration.PaymentMethod;
import com.is.pmt.orch.model.enumeration.PaymentStatus;
import com.is.pmt.orch.model.entity.PaymentTransaction;
import com.is.pmt.orch.model.dto.ProviderResponseDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

import java.util.Random;
import java.util.UUID;

/**
 * Mock Connector for Provider A (specialized in CARD payments).
 * Simulates processing latency, transient failures, and timeouts in a blocking way using Thread.sleep.
 */
@Slf4j
@Component
public class ProviderAConnector implements PaymentConnector {

    private final Random random = new Random();
    private static final String PROVIDER_NAME = "PROVIDER_A";

    @Value("${provider.a.failure-rate:15}")
    private int failureRate;

    @Value("${provider.a.timeout-rate:5}")
    private int timeoutRate;

    /**
     * Executes the payment transaction synchronously against mock Provider A.
     * Simulates processing delay, transient server errors, and timeouts based on configured thresholds.
     *
     * @param transaction the active payment transaction entity containing order metadata
     * @return a {@link ProviderResponseDto} representing the final transaction details returned by the provider
     * @throws Exception if a simulated transient server error or gateway timeout occurs
     */
    @Override
    public ProviderResponseDto execute(PaymentTransaction transaction) throws Exception {
        log.info("[{}] Processing transaction of {} {} for order {}", 
                PROVIDER_NAME, transaction.getAmount(), transaction.getCurrency(), transaction.getMerchantTransactionId());

        // Simulate processing delay between 200ms and 800ms
        int delayMs = 200 + random.nextInt(600);
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Transaction interrupted", e);
        }

        int roll = random.nextInt(100);

        if (roll < failureRate) {
            // Simulate transient server error
            log.warn("[{}] Simulated transient server error (500) for transaction {}", PROVIDER_NAME, transaction.getMerchantTransactionId());
            throw new RuntimeException("Simulated transient 500 Internal Server Error from " + PROVIDER_NAME);
        } else if (roll < (failureRate + timeoutRate)) {
            // Simulate API request timeout
            log.warn("[{}] Simulated connection timeout for transaction {}", PROVIDER_NAME, transaction.getMerchantTransactionId());
            throw new java.util.concurrent.TimeoutException("Simulated gateway timeout from " + PROVIDER_NAME);
        } else {
            // Success
            log.info("[{}] Payment SUCCESS for transaction {}", PROVIDER_NAME, transaction.getMerchantTransactionId());
            return ProviderResponseDto.builder()
                    .providerTransactionId("TXN-A-" + UUID.randomUUID())
                    .status(PaymentStatus.SUCCESS)
                    .providerName(PROVIDER_NAME)
                    .build();
        }
    }

    /**
     * Checks if this connector supports the payment method.
     * Specialized primarily in {@link PaymentMethod#CARD} routing.
     *
     * @param method the {@link PaymentMethod}
     * @return true if method is {@link PaymentMethod#CARD}, false otherwise
     */
    @Override
    public boolean supports(PaymentMethod method) {
        return method == PaymentMethod.CARD;
    }

    /**
     * Returns the name of the provider ("PROVIDER_A").
     *
     * @return the unique provider name string
     */
    @Override
    public String getProviderName() {
        return PROVIDER_NAME;
    }
}

