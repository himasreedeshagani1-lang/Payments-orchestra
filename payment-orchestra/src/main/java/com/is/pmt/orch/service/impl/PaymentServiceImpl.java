package com.is.pmt.orch.service.impl;

import com.is.pmt.orch.mapper.PaymentDetailsMapper;
import com.is.pmt.orch.connector.PaymentConnector;
import com.is.pmt.orch.model.dto.PaymentRequestDto;
import com.is.pmt.orch.model.dto.PaymentResponseDto;
import com.is.pmt.orch.model.dto.ProviderResponseDto;
import com.is.pmt.orch.model.entity.PaymentTransaction;
import com.is.pmt.orch.model.enumeration.PaymentStatus;
import com.is.pmt.orch.repository.PaymentTransactionRepository;
import com.is.pmt.orch.routing.RoutingEngine;
import com.is.pmt.orch.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.UUID;

import static com.is.pmt.orch.constants.Constants.MASKED_DETAILS;
import static com.is.pmt.orch.constants.Constants.MASKED_NUMBER;
import static com.is.pmt.orch.constants.ErrorMessages.UNSUPPORTED_PAYMENT_METHOD;


/**
 * Core Orchestration service that handles end-to-end payment processing in a standard synchronous model.
 * Manages database persistence synchronously and retries transient failures using a clean imperative loop.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private final PaymentTransactionRepository repository;
    private final RoutingEngine routingEngine;
    private final PaymentDetailsMapper paymentDetailsMapper;

    /**
     * Synchronously processes and orchestrates a client payment request.
     * <ol>
     *     <li>Saves the transaction with {@link PaymentStatus#INITIATED} state.</li>
     *     <li>Locates active gateway connector based on configured routes.</li>
     *     <li>Updates state to {@link PaymentStatus#PROCESSING}.</li>
     *     <li>Executes provider connector with a 4-attempt exponential backoff retry loop.</li>
     *     <li>Finalizes states to {@link PaymentStatus#SUCCESS} or {@link PaymentStatus#FAILED} and returns client DTO.</li>
     * </ol>
     *
     * @param requestDto the client-provided payment request parameters
     * @return a populated {@link PaymentResponseDto} reflecting the final execution status
     */
    @Override
    public PaymentResponseDto processPayment(PaymentRequestDto requestDto) {
        log.info("Starting payment orchestration for merchant transaction: {}", requestDto.getMerchantTransactionId());

        // 1. Initialize transaction in database (INITIATED status)
        PaymentTransaction initialTx = PaymentTransaction.buildPaymentTransaction(requestDto);
        initialTx.setPaymentMethodDetails(maskDetails(requestDto.getPaymentMethodDetails()));

        PaymentTransaction savedTx = repository.save(initialTx);
        UUID txId = savedTx.getId();

        // 2. Determine Route
        PaymentConnector connector = routingEngine.getRoute(savedTx.getPaymentMethod())
                .orElse(null);

        if (connector == null) {
            log.error("No route found for payment method: {}", savedTx.getPaymentMethod());
            return finalizeFailedPayment(txId, "NONE",
                    String.format(UNSUPPORTED_PAYMENT_METHOD, savedTx.getPaymentMethod()), 0);
        }

        String providerName = connector.getProviderName();
        savedTx.setProvider(providerName);
        savedTx.setStatus(PaymentStatus.PROCESSING);

        // Update provider and state to PROCESSING
        PaymentTransaction processingTx = repository.save(savedTx);

        // Core Retry Policy: Retry on transient errors up to 3 times (4 attempts total)
        int maxAttempts = 4;
        long backoffMs = 100;
        Exception lastException = null;
        ProviderResponseDto providerResponse = null;
        int completedAttempts = 0;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            completedAttempts = attempt;
            try {
                if (attempt > 1) {
                    log.warn("Retrying transaction {} with {} due to error: {}. Attempt {}/3", 
                            txId, providerName, lastException.getMessage(), attempt - 1);
                    updateRetryCount(txId, attempt - 1);
                }

                log.info("Executing payment attempt {} for transaction {} with provider {}", 
                        attempt, txId, providerName);
                providerResponse = connector.execute(processingTx);
                break; // success!
            } catch (Exception e) {
                lastException = e;
                backoffMs = getBackoffMs(attempt, maxAttempts, backoffMs);
            }
        }

        if (providerResponse != null) {
            log.info("Payment captured successfully by {}. Provider Transaction ID: {}", 
                    providerName, providerResponse.getProviderTransactionId());
            return finalizeSuccessfulPayment(txId, providerName, providerResponse.getProviderTransactionId(), completedAttempts - 1);
        }

        String errorMessage = lastException != null ? lastException.getMessage() : "Unknown error";
        log.error("Payment processing permanently failed for transaction {} with {}: {}",
                txId, providerName, errorMessage);
        return finalizeFailedPayment(txId, providerName, errorMessage, completedAttempts - 1);

    }

    /**
     * Helper calculation method executing backoff sleeps during gateway connector retries.
     *
     * @param attempt the current loop index
     * @param maxAttempts the maximum retries limit
     * @param backoffMs the active wait threshold in milliseconds
     * @return the calculated backoff milliseconds for the next iteration
     */
    private static long getBackoffMs(int attempt, int maxAttempts, long backoffMs) {
        if (attempt < maxAttempts) {
            try {
                Thread.sleep(backoffMs);
                backoffMs = Math.min(backoffMs * 2, 1000); // exponential backoff capped at 1s
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new RuntimeException("Retry wait interrupted", ie);
            }
        }
        return backoffMs;
    }

    /**
     * Synchronously retrieves a transaction by UUID from database, masking details.
     *
     * @param paymentId the transaction UUID primary key
     * @return a client-facing DTO
     */
    @Override
    public PaymentResponseDto getPaymentById(UUID paymentId) {

        var txn = repository.findByPaymentId(paymentId);
        txn.setPaymentMethodDetails(maskDetails(txn.getPaymentMethodDetails()));
        return paymentDetailsMapper.toPaymentResponseDto(txn, null);
    }

    /**
     * Synchronously retrieves a transaction by merchant ID from database, masking details.
     *
     * @param merchantTransactionId the client order identifier
     * @return a client-facing DTO, or null if empty
     */
    @Override
    public PaymentResponseDto getPaymentByMerchantTransactionId(String merchantTransactionId) {
        var txn = repository.findByMerchantTransactionId(merchantTransactionId);
        if (txn.isPresent()) {
            var tx = txn.get();
            tx.setPaymentMethodDetails(maskDetails(tx.getPaymentMethodDetails()));
            return paymentDetailsMapper.toPaymentResponseDto(tx, null);
        }
        return null;
    }

    /**
     * Synchronously retrieves all payment transaction records matching a specific payment method.
     * Masking payment details before generating DTO response objects.
     *
     * @param paymentMethod the payment method enum (CARD or UPI)
     * @return a {@link java.util.List} containing the matched transaction DTOs
     */
    @Override
    public java.util.List<PaymentResponseDto> getPaymentsByPaymentMethod(com.is.pmt.orch.model.enumeration.PaymentMethod paymentMethod) {
        log.info("Fetching all transaction history records for payment method: {}", paymentMethod);
        return repository.findByPaymentMethod(paymentMethod).stream()
                .map(tx -> {
                    tx.setPaymentMethodDetails(maskDetails(tx.getPaymentMethodDetails()));
                    return paymentDetailsMapper.toPaymentResponseDto(tx, null);
                })
                .collect(java.util.stream.Collectors.toList());
    }



    /**
     * Synchronously records the current number of completed gateway retry attempts in database.
     *
     * @param transactionId the active transaction UUID
     * @param attempts the retry count
     */
    private void updateRetryCount(UUID transactionId, int attempts) {
        repository.findById(transactionId).ifPresent(tx -> {
            tx.setRetryCount(attempts);
            repository.save(tx);
        });
    }

    /**
     * Finalizes the transaction status to SUCCESS in the database.
     *
     * @param id the transaction UUID primary key
     * @param provider the successful gateway provider name
     * @param providerTxId the external transaction ID generated by the gateway provider
     * @param retries the total completed retries count
     * @return the mapped response DTO
     */
    private PaymentResponseDto finalizeSuccessfulPayment(UUID id, String provider, String providerTxId, int retries) {
        PaymentTransaction tx = repository.findByPaymentId(id);

        tx.buildPaymentTransaction(PaymentStatus.SUCCESS, provider, retries);
        var saved = repository.save(tx);

        return paymentDetailsMapper.toPaymentResponseDto(saved, providerTxId);
    }

    /**
     * Finalizes the transaction status to FAILED in the database.
     *
     * @param id the transaction UUID primary key
     * @param provider the gateway provider name
     * @param reason the failure details or exception message
     * @param retries the total completed retries count
     * @return the mapped response DTO
     */
    private PaymentResponseDto finalizeFailedPayment(UUID id, String provider, String reason, int retries) {
        PaymentTransaction tx = repository.findByPaymentId(id);
        tx.buildPaymentTransaction(PaymentStatus.FAILED, provider, retries);
        tx.setFailureReason(reason);
        var savedTxn = repository.save(tx);

        return paymentDetailsMapper.toPaymentResponseDto(savedTxn, null);
    }

    /**
     * Masks sensitive details such as Credit Card Primary Account Numbers or UPI VPA IDs.
     *
     * @param details the raw detail string
     * @return the masked string
     */
    String maskDetails(String details) {

        if (details == null) {
            return MASKED_NUMBER;
        }
        var length = details.length();
        if (length < 4) {
            return MASKED_NUMBER;
        }
        if (details.contains("@")) {
            int idx = details.indexOf("@");
            return details.charAt(0) + "***" + details.substring(idx);
        } else {
            return String.format(MASKED_DETAILS, details.substring(length - 4));
        }
    }
}

