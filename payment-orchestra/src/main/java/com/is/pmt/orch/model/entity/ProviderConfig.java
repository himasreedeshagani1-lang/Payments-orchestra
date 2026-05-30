package com.is.pmt.orch.model.entity;

import com.is.pmt.orch.model.enumeration.PaymentMethod;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * JPA Entity representing dynamic route mapping configurations for specific payment methods.
 * Persisted in the `provider_configs` table in H2/PostgreSQL.
 */
@Entity
@Table(name = "provider_configs")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProviderConfig {

    /**
     * Unique database UUID primary key identifier of the configuration record.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /**
     * Payment method enum (CARD or UPI) which serves as a unique lookup key.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, unique = true)
    private PaymentMethod paymentMethod;

    /**
     * Downstream target payment provider gateway name (e.g. PROVIDER_A, PROVIDER_B).
     */
    @Column(name = "provider_name", nullable = false)
    private String providerName;

    /**
     * Switch indicator representing whether this configuration mapping is active.
     */
    @Column(name = "is_active", nullable = false)
    private Boolean isActive;

    /**
     * Audit timestamp representing when this configuration record was initially seeded or inserted.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Audit timestamp representing when this configuration record was last updated.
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
    }

    /**
     * JPA audit hook to automatically refresh timestamps before entity update.
     */
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}

