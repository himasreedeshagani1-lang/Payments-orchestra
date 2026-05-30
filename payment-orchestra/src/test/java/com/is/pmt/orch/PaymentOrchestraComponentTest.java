package com.is.pmt.orch;

import com.is.pmt.orch.model.enumeration.PaymentMethod;
import com.is.pmt.orch.model.dto.PaymentRequestDto;
import com.is.pmt.orch.model.dto.PaymentResponseDto;
import com.is.pmt.orch.model.enumeration.PaymentStatus;
import com.is.pmt.orch.model.dto.ErrorResponseDto;
import com.is.pmt.orch.model.entity.ProviderConfig;
import com.is.pmt.orch.repository.ProviderConfigRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-End Component Integration Test running in a pure, self-contained Java environment.
 * Leverages in-memory H2 database for PostgreSQL operations and an in-memory ConcurrentHashMap
 * stub for Redis operations.
 * Tests full REST execution, CARD/UPI routing, idempotency caching, and concurrency conflict resolution
 * without requiring Docker or any external database connections.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "provider.a.failure-rate=0",
        "provider.a.timeout-rate=0",
        "provider.b.failure-rate=0",
        "provider.b.timeout-rate=0",
        "spring.datasource.url=jdbc:h2:mem:componentdb;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"
})
@AutoConfigureWebTestClient
public class PaymentOrchestraComponentTest {

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private ProviderConfigRepository providerConfigRepository;

    @Test
    void testCardPaymentRouting_Success() {
        String idempotencyKey = "card-key-" + UUID.randomUUID();
        PaymentRequestDto request = PaymentRequestDto.builder()
                .merchantTransactionId("order-card-" + UUID.randomUUID())
                .amount(new BigDecimal("150.00"))
                .currency("INR")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("4111111111111234")
                .build();

        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(PaymentResponseDto.class)
                .consumeWith(result -> {
                    PaymentResponseDto response = result.getResponseBody();
                    assertNotNull(response);
                    assertNotNull(response.getId());
                    assertEquals(PaymentStatus.SUCCESS, response.getStatus());
                    assertEquals("PROVIDER_A", response.getProvider());
                    assertNotNull(response.getProviderTransactionId());
                    assertEquals(0, response.getRetryCount());
                });
    }

    @Test
    void testUpiPaymentRouting_Success() {
        String idempotencyKey = "upi-key-" + UUID.randomUUID();
        PaymentRequestDto request = PaymentRequestDto.builder()
                .merchantTransactionId("order-upi-" + UUID.randomUUID())
                .amount(new BigDecimal("75.50"))
                .currency("INR")
                .paymentMethod(PaymentMethod.UPI)
                .paymentMethodDetails("user@oksbi")
                .build();

        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(PaymentResponseDto.class)
                .consumeWith(result -> {
                    PaymentResponseDto response = result.getResponseBody();
                    assertNotNull(response);
                    assertEquals(PaymentStatus.SUCCESS, response.getStatus());
                    assertEquals("PROVIDER_B", response.getProvider());
                    assertNotNull(response.getProviderTransactionId());
                    assertEquals(0, response.getRetryCount());
                });
    }

    @Test
    void testIdempotencyCaching_Success() {
        String idempotencyKey = "idemp-key-" + UUID.randomUUID();
        PaymentRequestDto request = PaymentRequestDto.builder()
                .merchantTransactionId("order-idemp-" + UUID.randomUUID())
                .amount(new BigDecimal("299.99"))
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("4111111111119999")
                .build();

        // 1. Send first request - creates the payment (201 Created)
        EntityExchangeResult<PaymentResponseDto> firstResult = webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(PaymentResponseDto.class)
                .returnResult();

        PaymentResponseDto firstResponse = firstResult.getResponseBody();
        assertNotNull(firstResponse);

        // 2. Send second request with identical key - hit the in-memory Redis cache stub (200 OK)
        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Idempotent-Replay", "true")
                .expectBody(PaymentResponseDto.class)
                .consumeWith(secondResult -> {
                    PaymentResponseDto secondResponse = secondResult.getResponseBody();
                    assertNotNull(secondResponse);
                    assertEquals(firstResponse.getId(), secondResponse.getId());
                    assertEquals(firstResponse.getStatus(), secondResponse.getStatus());
                    assertEquals(firstResponse.getProviderTransactionId(), secondResponse.getProviderTransactionId());
                });
    }

    @Test
    void testConcurrentIdempotency_ConflictResolution() {
        String idempotencyKey = "concurrent-key-" + UUID.randomUUID();
        PaymentRequestDto request = PaymentRequestDto.builder()
                .merchantTransactionId("order-concurrent-" + UUID.randomUUID())
                .amount(new BigDecimal("10.00"))
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("4111111111111111")
                .build();

        List<org.springframework.http.HttpStatusCode> statusCodes = new CopyOnWriteArrayList<>();

        // Send 2 identical requests concurrently in parallel threads
        Flux.range(1, 2)
                .parallel()
                .runOn(Schedulers.boundedElastic())
                .map(i -> {
                    var result = webTestClient.post()
                            .uri("/api/v1/payments")
                            .header("Idempotency-Key", idempotencyKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .bodyValue(request)
                            .exchange()
                            .returnResult(PaymentResponseDto.class);
                    return result.getStatus();
                })
                .sequential()
                .collectList()
                .doOnNext(list -> statusCodes.addAll(list))
                .block();

        // One request must succeed (201 Created) and the other must be rejected as duplicate in-progress (409 Conflict)
        assertTrue(statusCodes.contains(HttpStatus.CREATED), "Should contain a 201 Created status");
        assertTrue(statusCodes.contains(HttpStatus.CONFLICT), "Should contain a 409 Conflict status");
    }

    @Test
    void testRequestValidation_BadRequest() {
        String idempotencyKey = "validation-key-" + UUID.randomUUID();
        // Negative amount and blank currency
        PaymentRequestDto request = PaymentRequestDto.builder()
                .merchantTransactionId("order-val-" + UUID.randomUUID())
                .amount(new BigDecimal("-5.00"))
                .currency("")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("4111111111111111")
                .build();

        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(ErrorResponseDto.class)
                .consumeWith(result -> {
                    ErrorResponseDto error = result.getResponseBody();
                    assertNotNull(error);
                    assertEquals("INVALID_INPUT", error.getErrorCode());
                    assertTrue(error.getMessage().contains("Validation failed"));
                    assertNotNull(error.getTimestamp());
                });
    }

    @Test
    void testTransactionNotFound_404() {
        UUID nonExistentId = UUID.randomUUID();
        webTestClient.get()
                .uri("/api/v1/payments/" + nonExistentId)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody(ErrorResponseDto.class)
                .consumeWith(result -> {
                    ErrorResponseDto error = result.getResponseBody();
                    assertNotNull(error);
                    assertEquals("TRANSACTION_NOT_FOUND", error.getErrorCode());
                    assertTrue(error.getMessage().contains("Transaction not found"));
                });
    }

    @Test
    void testDuplicateTransaction_DataIntegrityConflict() {
        String merchantTxId = "order-dup-" + UUID.randomUUID();
        PaymentRequestDto request1 = PaymentRequestDto.builder()
                .merchantTransactionId(merchantTxId)
                .amount(new BigDecimal("100.00"))
                .currency("INR")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("4111111111111111")
                .build();

        // 1. Send first request - should succeed
        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", "key-1-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request1)
                .exchange()
                .expectStatus().isCreated();

        // 2. Send second request with identical merchantTransactionId but DIFFERENT Idempotency-Key (bypassing Redis cache)
        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", "key-2-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request1)
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.CONFLICT)
                .expectBody(ErrorResponseDto.class)
                .consumeWith(result -> {
                    ErrorResponseDto error = result.getResponseBody();
                    assertNotNull(error);
                    assertEquals("DUPLICATE_TRANSACTION", error.getErrorCode());
                    assertTrue(error.getMessage().contains("Duplicate transaction or key violation error"));
                });
    }

    @Test
    void testDynamicDatabaseRoutingUpdate() {
        String idempotencyKey1 = "route-key-1-" + UUID.randomUUID();
        PaymentRequestDto request1 = PaymentRequestDto.builder()
                .merchantTransactionId("order-route-1-" + UUID.randomUUID())
                .amount(new BigDecimal("50.00"))
                .currency("INR")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("4111111111111111")
                .build();

        // 1. Send first request. Under default seeded configuration, CARD is routed to PROVIDER_A
        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", idempotencyKey1)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request1)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(PaymentResponseDto.class)
                .consumeWith(result -> {
                    PaymentResponseDto response = result.getResponseBody();
                    assertNotNull(response);
                    assertEquals("PROVIDER_A", response.getProvider());
                });

        // 2. Update dynamic routing database table: CARD is now routed to PROVIDER_B!
        ProviderConfig cardConfig = providerConfigRepository.findByPaymentMethodAndIsActiveTrue(PaymentMethod.CARD)
                .orElseThrow(() -> new IllegalStateException("Default card config not seeded"));
        cardConfig.setProviderName("PROVIDER_B");
        providerConfigRepository.save(cardConfig);

        // 3. Send second request. It should now instantly route to PROVIDER_B!
        String idempotencyKey2 = "route-key-2-" + UUID.randomUUID();
        PaymentRequestDto request2 = PaymentRequestDto.builder()
                .merchantTransactionId("order-route-2-" + UUID.randomUUID())
                .amount(new BigDecimal("60.00"))
                .currency("INR")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("4111111111111111")
                .build();

        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", idempotencyKey2)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request2)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(PaymentResponseDto.class)
                .consumeWith(result -> {
                    PaymentResponseDto response = result.getResponseBody();
                    assertNotNull(response);
                    assertEquals("PROVIDER_B", response.getProvider());
                });
                
        // Cleanup: Restore CARD to PROVIDER_A default mapping so other tests are not affected
        cardConfig.setProviderName("PROVIDER_A");
        providerConfigRepository.save(cardConfig);
    }

    @Test
    void testGetPaymentsByMethod_Success() {
        String cardIdempKey = "getby-card-" + UUID.randomUUID();
        PaymentRequestDto cardRequest = PaymentRequestDto.builder()
                .merchantTransactionId("order-getby-card-" + UUID.randomUUID())
                .amount(new BigDecimal("120.00"))
                .currency("INR")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("4111111111111234")
                .build();

        // 1. Create a CARD transaction
        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", cardIdempKey)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(cardRequest)
                .exchange()
                .expectStatus().isCreated();

        // 2. Fetch all transactions under CARD payment method
        webTestClient.get()
                .uri("/api/v1/payments/method/CARD")
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(PaymentResponseDto.class)
                .consumeWith(result -> {
                    List<PaymentResponseDto> list = result.getResponseBody();
                    assertNotNull(list);
                    assertFalse(list.isEmpty());
                    
                    // All elements in the list must be CARD payments
                    for (PaymentResponseDto response : list) {
                        assertEquals(PaymentMethod.CARD, response.getPaymentMethod());
                        assertNotNull(response.getStatus());
                    }
                });
    }



    /**
     * Test Configuration registering thread-safe in-memory stubs for Redis connection factory 
     * and StringTemplate so that integration tests run flawlessly without a local Redis server.
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class TestRedisConfig {

        @Bean
        @Primary
        public RedisConnectionFactory redisConnectionFactory() {
            return Mockito.mock(RedisConnectionFactory.class);
        }

        @Bean
        @Primary
        @SuppressWarnings("unchecked")
        public StringRedisTemplate stringRedisTemplate() {
            StringRedisTemplate template = Mockito.mock(StringRedisTemplate.class);
            ValueOperations<String, String> valOps = Mockito.mock(ValueOperations.class);
            
            ConcurrentHashMap<String, String> inMemoryStore = new ConcurrentHashMap<>();

            // Stub opsForValue().setIfAbsent(key, value, timeout)
            Mockito.when(valOps.setIfAbsent(Mockito.anyString(), Mockito.anyString(), Mockito.any(Duration.class)))
                    .thenAnswer(invocation -> {
                        String key = invocation.getArgument(0);
                        String value = invocation.getArgument(1);
                        String prev = inMemoryStore.putIfAbsent(key, value);
                        return prev == null;
                    });

            // Stub opsForValue().get(key)
            Mockito.when(valOps.get(Mockito.anyString()))
                    .thenAnswer(invocation -> {
                        String key = invocation.getArgument(0);
                        return inMemoryStore.get(key);
                    });

            // Stub opsForValue().set(key, value, timeout)
            Mockito.doAnswer(invocation -> {
                String key = invocation.getArgument(0);
                String value = invocation.getArgument(1);
                inMemoryStore.put(key, value);
                return null;
            }).when(valOps).set(Mockito.anyString(), Mockito.anyString(), Mockito.any(Duration.class));

            Mockito.when(template.opsForValue()).thenReturn(valOps);

            // Stub delete(key)
            Mockito.when(template.delete(Mockito.anyString()))
                    .thenAnswer(invocation -> {
                        String key = invocation.getArgument(0);
                        Object removed = inMemoryStore.remove(key);
                        return removed != null;
                    });

            return template;
        }
    }
}
