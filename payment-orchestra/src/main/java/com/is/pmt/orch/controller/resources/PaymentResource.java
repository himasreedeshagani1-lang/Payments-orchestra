package com.is.pmt.orch.controller.resources;

import com.is.pmt.orch.controller.PaymentController;
import org.springframework.data.redis.RedisConnectionFailureException;
import tools.jackson.databind.ObjectMapper;
import com.is.pmt.orch.model.dto.PaymentRequestDto;
import com.is.pmt.orch.model.dto.PaymentResponseDto;
import com.is.pmt.orch.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.UUID;

import static com.is.pmt.orch.model.enumeration.PaymentStatus.PROCESSING;

/**
 * Controller implementation that acts as the Resource Layer in standard Spring MVC.
 * Handles primary idempotency checks and caching using StringRedisTemplate with a 6-hour TTL,
 * falls back to database-level lookup if Redis is unreachable,
 * and delegates actual business logic to the PaymentService.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class PaymentResource implements PaymentController {

    private final PaymentService paymentService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    private static final String IDEMPOTENCY_PREFIX = "idempotency:";
    private static final Duration TTL = Duration.ofHours(6);


    /**
     * REST Endpoint to create and orchestrate a new payment.
     * Enforces strict idempotency checking using an atomic Redis-based lock
     * with standard database-level query fallbacks if the cache is unreachable.
     *
     * @param idempotencyKey the unique client-supplied string header to prevent duplicate runs
     * @param requestDto details of the payment request payload
     * @return the {@link ResponseEntity} containing {@link PaymentResponseDto}
     */
    @Override
    public ResponseEntity<PaymentResponseDto> createPayment(String idempotencyKey, PaymentRequestDto requestDto) {

        String cacheKey = IDEMPOTENCY_PREFIX + idempotencyKey;

        boolean isNewKey = false;

        try {
            // Try to atomically set key to "PROCESSING" in Redis
            isNewKey = redisTemplate.opsForValue()
                    .setIfAbsent(cacheKey, PROCESSING.name(), TTL);
        } catch (Exception e) {
            // Fallback to DB query ONLY if it is a Redis connection error
            if (e instanceof RedisConnectionFailureException) {
                log.warn("Redis operations failed. Falling back to database for idempotency check. Error: {}", e.getMessage());
                return handleDbIdempotencyFallback(idempotencyKey, requestDto, cacheKey);
            }
            throw e;
        }
            
        if (isNewKey) {
            log.info("Acquired idempotency lock for key: {}", idempotencyKey);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(processPayment(idempotencyKey, requestDto, cacheKey));
        }
        
        // Key already exists, retrieve cached response
        String cachedValue = redisTemplate.opsForValue().get(cacheKey);
        if ("PROCESSING".equals(cachedValue)) {
            log.warn("Concurrent duplicate request detected for key: {}", idempotencyKey);
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        } else {
            log.info("Idempotent hit. Returning cached response for key: {}", idempotencyKey);
            PaymentResponseDto response = deserialize(cachedValue);
            return ResponseEntity.ok()
                    .header("X-Idempotent-Replay", "true")
                    .body(response);
    }

    /**
     * Executes core business processing via {@link PaymentService} and caches the response.
     * Releases the acquired Redis lock atomically if processing encounters an exception.
     *
     * @param idempotencyKey the client idempotency lock key
     * @param requestDto the request payload
     * @param cacheKey the Redis cache key string
     * @return the processed {@link PaymentResponseDto} details
     */
    private PaymentResponseDto processPayment(String idempotencyKey, PaymentRequestDto requestDto, String cacheKey) {
        try {
            // Process the actual business logic
            PaymentResponseDto response = paymentService.processPayment(requestDto);
            String json = serialize(response);

            try {
                redisTemplate.opsForValue().set(cacheKey, json, TTL);
            } catch (Exception redisErr) {
                log.error("Redis write-back error: {}", redisErr.getMessage());
            }

            return response;
        } catch (Exception exception) {
            log.error("Error processing payment with key {}, releasing lock {}", idempotencyKey, exception.getMessage());
            try {
                redisTemplate.delete(cacheKey);
            } catch (Exception redisErr) {
                log.error("Redis delete error: {}", redisErr.getMessage());
            }
            throw exception; // Propagate business exceptions out to the Exception Handler
        }
    }

    /**
     * REST Endpoint to synchronously retrieve payment transaction details by UUID.
     *
     * @param paymentId the unique database transaction UUID identifier
     * @return the {@link ResponseEntity} containing the matched {@link PaymentResponseDto}
     */
    @Override
    public ResponseEntity<PaymentResponseDto> getPayment(UUID paymentId) {
        PaymentResponseDto response = paymentService.getPaymentById(paymentId);
        return ResponseEntity.ok(response);
    }

    /**
     * REST Endpoint to synchronously retrieve all transaction history records matching a specific payment method.
     *
     * @param paymentMethod the payment method enum (CARD or UPI)
     * @return the {@link ResponseEntity} wrapping the matched list of {@link PaymentResponseDto} details
     */
    @Override
    public ResponseEntity<java.util.List<PaymentResponseDto>> getPaymentsByMethod(
            com.is.pmt.orch.model.enumeration.PaymentMethod paymentMethod) {
        log.info("REST request to fetch all transactions under payment method: {}", paymentMethod);
        java.util.List<PaymentResponseDto> response = paymentService.getPaymentsByPaymentMethod(paymentMethod);
        return ResponseEntity.ok(response);
    }


    /**
     * Secondary database-level lookup fallback in case the primary Redis cache is offline.
     * Replays completed transactions or returns conflict responses for pending transactions.
     *
     * @param idempotencyKey the client idempotency lock key
     * @param requestDto the request payload
     * @param cacheKey the Redis cache key string
     * @return the {@link ResponseEntity} reflecting database transaction state
     */
    private ResponseEntity<PaymentResponseDto> handleDbIdempotencyFallback(String idempotencyKey, PaymentRequestDto requestDto, String cacheKey) {
        PaymentResponseDto response = paymentService.getPaymentByMerchantTransactionId(requestDto.getMerchantTransactionId());
        if (response == null) {
            return ResponseEntity.status(HttpStatus.CREATED).body(processPayment(idempotencyKey, requestDto, cacheKey)); // Process as new if not found in DB
        }

        if (response.isProcessing() || response.isInitiated()) {
            log.warn("DB Fallback: Concurrent duplicate request detected for merchant transaction: {}", 
                    requestDto.getMerchantTransactionId());
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }

        log.info("DB Fallback: Returning saved transaction response for merchant transaction: {}", 
                requestDto.getMerchantTransactionId());
        return ResponseEntity.ok()
                .header("X-Idempotent-Replay-DB", "true")
                .body(response);
    }

    /**
     * Helper utility to serialize a response DTO to standard JSON format.
     *
     * @param dto the response DTO to serialize
     * @return JSON string representation
     * @throws RuntimeException if Jackson serialization fails
     */
    private String serialize(PaymentResponseDto dto) {
        try {
            return objectMapper.writeValueAsString(dto);
        } catch (Exception e) {
            log.error("Failed to serialize PaymentResponseDto to JSON", e);
            throw new RuntimeException("Serialization failure", e);
        }
    }

    /**
     * Helper utility to deserialize a JSON string back to a response DTO.
     *
     * @param json the JSON string to deserialize
     * @return the deserialized {@link PaymentResponseDto}
     * @throws RuntimeException if Jackson deserialization fails
     */
    private PaymentResponseDto deserialize(String json) {
        try {
            return objectMapper.readValue(json, PaymentResponseDto.class);
        } catch (Exception e) {
            log.error("Failed to deserialize JSON to PaymentResponseDto", e);
            throw new RuntimeException("Deserialization failure", e);
        }
    }
}

