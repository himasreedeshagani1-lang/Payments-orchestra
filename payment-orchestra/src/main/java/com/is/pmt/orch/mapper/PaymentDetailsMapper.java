package com.is.pmt.orch.mapper;

import com.is.pmt.orch.model.dto.PaymentResponseDto;
import com.is.pmt.orch.model.entity.PaymentTransaction;
import org.springframework.stereotype.Component;

/**
 * Hand-written mapper component replacing the MapStruct code generator to ensure
 * reliable compilation and execution without maven annotation processor conflicts.
 */
@Component
public class PaymentDetailsMapper {

    /**
     * Maps a {@link PaymentTransaction} database entity to a client-facing {@link PaymentResponseDto}.
     * Injecting the providerTransactionId dynamically at mapping runtime.
     *
     * @param transaction the database transaction record to map from
     * @param providerTxId the unique transaction identifier returned by the downstream gateway provider
     * @return the populated {@link PaymentResponseDto}, or null if the source transaction is null
     */
    public PaymentResponseDto toPaymentResponseDto(PaymentTransaction transaction, String providerTxId) {
        if (transaction == null) {
            return null;
        }

        return PaymentResponseDto.builder()
                .id(transaction.getId())
                .merchantTransactionId(transaction.getMerchantTransactionId())
                .amount(transaction.getAmount())
                .currency(transaction.getCurrency())
                .paymentMethod(transaction.getPaymentMethod())
                .status(transaction.getStatus())
                .provider(transaction.getProvider())
                .retryCount(transaction.getRetryCount())
                .failureReason(transaction.getFailureReason())
                .providerTransactionId(providerTxId)
                .build();
    }
}

