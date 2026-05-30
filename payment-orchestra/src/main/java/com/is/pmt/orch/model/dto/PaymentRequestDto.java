package com.is.pmt.orch.model.dto;

import com.is.pmt.orch.model.enumeration.PaymentMethod;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

/**
 * Client request DTO payload for payment creation and initiation.
 * Contains validated parameter attributes required for transaction routing and processing.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PaymentRequestDto {

    /**
     * Unique client/merchant order identifier to verify transaction uniqueness.
     */
    @NotBlank(message = "Merchant transaction ID cannot be blank")
    @JsonProperty("MerchantTransactionId")
    private String merchantTransactionId;

    /**
     * Transaction monetary amount, must be positive decimal strictly greater than zero.
     */
    @NotNull(message = "Amount cannot be null")
    @Positive(message = "Amount must be greater than zero")
    @JsonProperty("Amount")
    private BigDecimal amount;

    /**
     * Transaction monetary currency denomination format (e.g. "USD", "INR").
     */
    @NotBlank(message = "Currency cannot be blank")
    @JsonProperty("Currency")
    private String currency;

    /**
     * Client-selected payment method, either CARD or UPI.
     */
    @NotNull(message = "Payment method cannot be null")
    @JsonProperty("PaymentMethod")
    private PaymentMethod paymentMethod;

    /**
     * Sensitive details for payment method (e.g., Credit Card numbers or UPI VPA address).
     * These details are automatically masked before logging or rendering.
     */
    @NotBlank(message = "Payment method details cannot be blank")
    @JsonProperty("PaymentMethodDetails")
    private String paymentMethodDetails;
}


