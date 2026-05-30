package com.is.pmt.orch.service;

import com.is.pmt.orch.mapper.PaymentDetailsMapper;
import com.is.pmt.orch.connector.PaymentConnector;
import com.is.pmt.orch.model.dto.PaymentRequestDto;
import com.is.pmt.orch.model.dto.PaymentResponseDto;
import com.is.pmt.orch.model.dto.ProviderResponseDto;
import com.is.pmt.orch.model.entity.PaymentTransaction;
import com.is.pmt.orch.model.enumeration.PaymentMethod;
import com.is.pmt.orch.model.enumeration.PaymentStatus;
import com.is.pmt.orch.repository.PaymentTransactionRepository;
import com.is.pmt.orch.routing.RoutingEngine;
import com.is.pmt.orch.service.impl.PaymentServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for PaymentServiceImpl using Mockito under standard Spring MVC synchronous model.
 * Tests happy path routing, successful retries on transient errors, and permanent failure transitions.
 */
@ExtendWith(MockitoExtension.class)
public class PaymentServiceImplTest {

    @Mock
    private PaymentTransactionRepository repository;

    @Mock
    private RoutingEngine routingEngine;

    @Mock
    private PaymentConnector connector;

    @Mock
    private PaymentDetailsMapper paymentDetailsMapper;

    private PaymentServiceImpl paymentService;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentServiceImpl(repository, routingEngine, paymentDetailsMapper);
    }

    @Test
    void processPayment_SuccessOnFirstAttempt() throws Exception {
        PaymentRequestDto request = PaymentRequestDto.builder()
                .merchantTransactionId("order-1")
                .amount(BigDecimal.TEN)
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("1234567890123456")
                .build();

        PaymentTransaction initialTx = PaymentTransaction.builder()
                .id(UUID.randomUUID())
                .merchantTransactionId("order-1")
                .amount(BigDecimal.TEN)
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("**** **** **** 3456")
                .status(PaymentStatus.INITIATED)
                .retryCount(0)
                .build();

        ProviderResponseDto providerResponse = ProviderResponseDto.builder()
                .providerTransactionId("txn-abc")
                .status(PaymentStatus.SUCCESS)
                .providerName("PROVIDER_A")
                .build();

        PaymentResponseDto expectedResponse = PaymentResponseDto.builder()
                .id(initialTx.getId())
                .merchantTransactionId("order-1")
                .amount(BigDecimal.TEN)
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .status(PaymentStatus.SUCCESS)
                .provider("PROVIDER_A")
                .providerTransactionId("txn-abc")
                .retryCount(0)
                .build();

        when(repository.save(any(PaymentTransaction.class))).thenReturn(initialTx);
        when(repository.findByPaymentId(any(UUID.class))).thenReturn(initialTx);
        when(routingEngine.getRoute(PaymentMethod.CARD)).thenReturn(Optional.of(connector));
        when(connector.getProviderName()).thenReturn("PROVIDER_A");
        when(connector.execute(any(PaymentTransaction.class))).thenReturn(providerResponse);
        when(paymentDetailsMapper.toPaymentResponseDto(any(PaymentTransaction.class), any())).thenReturn(expectedResponse);

        PaymentResponseDto response = paymentService.processPayment(request);

        assertNotNull(response);
        assertEquals(PaymentStatus.SUCCESS, response.getStatus());
        assertEquals("PROVIDER_A", response.getProvider());
        assertEquals("txn-abc", response.getProviderTransactionId());
        assertEquals(0, response.getRetryCount());

        verify(connector, times(1)).execute(any());
    }

    @Test
    void processPayment_RetryAndThenSuccess() throws Exception {
        PaymentRequestDto request = PaymentRequestDto.builder()
                .merchantTransactionId("order-2")
                .amount(BigDecimal.TEN)
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("1234567890123456")
                .build();

        PaymentTransaction initialTx = PaymentTransaction.builder()
                .id(UUID.randomUUID())
                .merchantTransactionId("order-2")
                .amount(BigDecimal.TEN)
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .status(PaymentStatus.INITIATED)
                .retryCount(0)
                .build();

        ProviderResponseDto providerResponse = ProviderResponseDto.builder()
                .providerTransactionId("txn-success-retry")
                .status(PaymentStatus.SUCCESS)
                .providerName("PROVIDER_A")
                .build();

        PaymentResponseDto expectedResponse = PaymentResponseDto.builder()
                .id(initialTx.getId())
                .merchantTransactionId("order-2")
                .amount(BigDecimal.TEN)
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .status(PaymentStatus.SUCCESS)
                .provider("PROVIDER_A")
                .providerTransactionId("txn-success-retry")
                .retryCount(1)
                .build();

        when(repository.save(any(PaymentTransaction.class))).thenReturn(initialTx);
        when(repository.findByPaymentId(any(UUID.class))).thenReturn(initialTx);
        when(routingEngine.getRoute(PaymentMethod.CARD)).thenReturn(Optional.of(connector));
        when(connector.getProviderName()).thenReturn("PROVIDER_A");
        when(paymentDetailsMapper.toPaymentResponseDto(any(PaymentTransaction.class), any())).thenReturn(expectedResponse);

        // First attempt: error, Second attempt: success
        when(connector.execute(any(PaymentTransaction.class)))
                .thenThrow(new RuntimeException("Simulated transient error"))
                .thenReturn(providerResponse);

        PaymentResponseDto response = paymentService.processPayment(request);

        assertNotNull(response);
        assertEquals(PaymentStatus.SUCCESS, response.getStatus());
        assertEquals("PROVIDER_A", response.getProvider());
        assertEquals("txn-success-retry", response.getProviderTransactionId());
        assertEquals(1, response.getRetryCount()); // 1 retry attempt

        verify(connector, times(2)).execute(any());
    }

    @Test
    void processPayment_ExceedMaxRetries_Failed() throws Exception {
        PaymentRequestDto request = PaymentRequestDto.builder()
                .merchantTransactionId("order-3")
                .amount(BigDecimal.TEN)
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .paymentMethodDetails("1234567890123456")
                .build();

        PaymentTransaction initialTx = PaymentTransaction.builder()
                .id(UUID.randomUUID())
                .merchantTransactionId("order-3")
                .amount(BigDecimal.TEN)
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .status(PaymentStatus.INITIATED)
                .retryCount(0)
                .build();

        PaymentResponseDto expectedResponse = PaymentResponseDto.builder()
                .id(initialTx.getId())
                .merchantTransactionId("order-3")
                .amount(BigDecimal.TEN)
                .currency("USD")
                .paymentMethod(PaymentMethod.CARD)
                .status(PaymentStatus.FAILED)
                .provider("PROVIDER_A")
                .failureReason("Transient fail")
                .retryCount(3)
                .build();

        when(repository.save(any(PaymentTransaction.class))).thenReturn(initialTx);
        when(repository.findByPaymentId(any(UUID.class))).thenReturn(initialTx);
        when(routingEngine.getRoute(PaymentMethod.CARD)).thenReturn(Optional.of(connector));
        when(connector.getProviderName()).thenReturn("PROVIDER_A");
        when(paymentDetailsMapper.toPaymentResponseDto(any(PaymentTransaction.class), any())).thenReturn(expectedResponse);

        // Fail 4 times total (1 initial + 3 retries)
        when(connector.execute(any(PaymentTransaction.class)))
                .thenThrow(new RuntimeException("Transient fail"));

        PaymentResponseDto response = paymentService.processPayment(request);

        assertNotNull(response);
        assertEquals(PaymentStatus.FAILED, response.getStatus());
        assertEquals("PROVIDER_A", response.getProvider());
        assertEquals("Transient fail", response.getFailureReason());
        assertEquals(3, response.getRetryCount()); // Max retries = 3

        verify(connector, times(4)).execute(any());
    }
}
