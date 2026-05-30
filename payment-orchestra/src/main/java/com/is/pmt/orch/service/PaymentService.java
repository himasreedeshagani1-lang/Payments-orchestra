package com.is.pmt.orch.service;

import com.is.pmt.orch.model.dto.PaymentRequestDto;
import com.is.pmt.orch.model.dto.PaymentResponseDto;

import java.util.UUID;

public interface PaymentService {
    /**
     * Orchestrates and processes the payment request.
     * Includes database persistence, dynamic routing, and retry logic.
     *
     * @param requestDto the payment initiation DTO
     * @return the processed PaymentResponseDto
     */
    PaymentResponseDto processPayment(PaymentRequestDto requestDto);

    /**
     * Fetches details and status of an existing payment transaction.
     *
     * @param paymentId the unique database transaction ID
     * @return the PaymentResponseDto, or empty/error if not found
     */
    PaymentResponseDto getPaymentById(UUID paymentId);

    /**
     * Fetches details and status of an existing payment transaction by the client's merchant transaction ID.
     * Useful for database fallback during idempotency checks if Redis is unavailable.
     *
     * @param merchantTransactionId the unique client-provided transaction/order ID
     * @return the PaymentResponseDto, or null if not found
     */
    PaymentResponseDto getPaymentByMerchantTransactionId(String merchantTransactionId);

    /**
     * Synchronously retrieves all payment transaction records matching a specific payment method.
     *
     * @param paymentMethod the payment method enum (CARD or UPI)
     * @return a {@link java.util.List} containing the matched transaction DTOs
     */
    java.util.List<PaymentResponseDto> getPaymentsByPaymentMethod(com.is.pmt.orch.model.enumeration.PaymentMethod paymentMethod);
}
