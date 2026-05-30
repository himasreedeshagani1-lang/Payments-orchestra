package com.is.pmt.orch.controller;

import com.is.pmt.orch.model.dto.PaymentRequestDto;
import com.is.pmt.orch.model.dto.PaymentResponseDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.UUID;

/**
 * REST Controller interface defining endpoints for payment initiation and retrieval in Spring MVC.
 */
public interface PaymentController {

    /**
     * Endpoint to create and orchestrate a new payment.
     * Enforces the presence of an Idempotency-Key header.
     *
     * @param idempotencyKey unique key provided by the client to prevent double-processing
     * @param requestDto details of the payment request
     * @return the ResponseEntity containing the PaymentResponseDto
     */
    @PostMapping("/api/v1/payments")
    ResponseEntity<PaymentResponseDto> createPayment(
            @NotBlank(message = "Idempotency-Key is required")
            @RequestHeader(value = "Idempotency-Key") String idempotencyKey,
            @Valid @NotNull @RequestBody PaymentRequestDto requestDto
    );

    /**
     * Endpoint to fetch details of an existing payment.
     *
     * @param paymentId unique ID of the payment transaction
     * @return the ResponseEntity containing the PaymentResponseDto
     */
    @GetMapping("/api/v1/payments/{paymentId}")
    ResponseEntity<PaymentResponseDto> getPayment(
            @PathVariable("paymentId") UUID paymentId
    );

    /**
     * Endpoint to fetch all transactions matching a specific payment method.
     *
     * @param paymentMethod the payment method enum (CARD or UPI)
     * @return the ResponseEntity wrapping the matched list of PaymentResponseDto objects
     */
    @GetMapping("/api/v1/payments/method/{paymentMethod}")
    ResponseEntity<java.util.List<PaymentResponseDto>> getPaymentsByMethod(
            @PathVariable("paymentMethod") com.is.pmt.orch.model.enumeration.PaymentMethod paymentMethod
    );
}
