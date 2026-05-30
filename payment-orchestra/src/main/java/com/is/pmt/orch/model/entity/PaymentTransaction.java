package com.is.pmt.orch.model.entity;

import com.is.pmt.orch.model.enumeration.PaymentMethod;
import com.is.pmt.orch.model.enumeration.PaymentStatus;
import com.is.pmt.orch.model.dto.PaymentRequestDto;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * JPA Entity representing the primary payment transaction audit records.
 * Persisted in the `payment_transactions` table in H2/PostgreSQL.
 */
@Entity
@Table(name = "payment_transactions")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentTransaction {

    /**
     * Unique database UUID primary key identifier of the payment transaction.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /**
     * Client/merchant order identifier matching the request order reference.
     */
    @Column(name = "merchant_transaction_id", nullable = false, unique = true)
    private String merchantTransactionId;

    /**
     * Transaction monetary amount.
     */
    @Column(name = "amount", nullable = false)
    private BigDecimal amount;

    /**
     * Transaction monetary currency denomination.
     */
    @Column(name = "currency", nullable = false)
    private String currency;

    /**
     * Payment method enum (CARD or UPI).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false)
    private PaymentMethod paymentMethod;

    /**
     * Masked transaction method details (e.g. Card primary account numbers or UPI VPAs).
     */
    @Column(name = "payment_method_details")
    private String paymentMethodDetails;

    /**
     * Processing status state enum (INITIATED, PROCESSING, SUCCESS, FAILED).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private PaymentStatus status;

    /**
     * Dynamic matched gateway provider name (e.g. PROVIDER_A, PROVIDER_B).
     */
    @Column(name = "provider")
    private String provider;

    /**
     * Total number of completed gateway retry attempts.
     */
    @Column(name = "retry_count", nullable = false)
    private Integer retryCount;

    /**
     * Diagnostic detail string if the payment failed permanently.
     */
    @Column(name = "failure_reason")
    private String failureReason;

    /**
     * Audit timestamp representing when this transaction record was initially processed.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Audit timestamp representing when this transaction record was last updated.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * JPA audit hook to automatically initialize timestamps and defaults before entity insert.
     */
    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (retryCount == null) {
            retryCount = 0;
        }
    }

    /**
     * JPA audit hook to automatically refresh timestamps before entity update.
     */
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    /**
     * Helper routine to build and modify transaction state during processing cycles.
     *
     * @param status the final payment status state
     * @param provider the matched executing gateway provider name
     * @param retryCount the completed gateway retry count
     */
    public void buildPaymentTransaction(PaymentStatus status, String provider, int retryCount) {
        this.status = status;
        this.provider = provider;
        this.retryCount = retryCount;
    }

    /**
     * Factory generator method to instantiate a new {@link PaymentTransaction} record
     * under the INITIATED state using raw request parameters.
     *
     * @param requestDto client request payload details
     * @return the generated transaction entity
     */
    public static PaymentTransaction buildPaymentTransaction(PaymentRequestDto requestDto) {
        return PaymentTransaction.builder()
                .merchantTransactionId(requestDto.getMerchantTransactionId())
                .amount(requestDto.getAmount())
                .currency(requestDto.getCurrency())
                .paymentMethod(requestDto.getPaymentMethod())
                .paymentMethodDetails(requestDto.getPaymentMethodDetails())
                .status(PaymentStatus.INITIATED)
                .retryCount(0)
                .build();
    }
}

