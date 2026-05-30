package com.is.pmt.orch.routing;

import com.is.pmt.orch.connector.PaymentConnector;
import com.is.pmt.orch.model.enumeration.PaymentMethod;
import com.is.pmt.orch.model.entity.ProviderConfig;
import com.is.pmt.orch.repository.ProviderConfigRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Intelligent Routing Engine that dynamically selects the payment connector 
 * based on configurations defined in the database.
 * Supports active hot-routing updates dynamically at runtime.
 */
@Slf4j
@Component
public class RoutingEngine {

    private final List<PaymentConnector> connectors;
    private final ProviderConfigRepository providerConfigRepository;

    /**
     * Constructs a RoutingEngine injecting all spring-managed connectors and configurations.
     *
     * @param connectors the list of available gateway connectors
     * @param providerConfigRepository the active provider database configurations
     */
    public RoutingEngine(List<PaymentConnector> connectors, ProviderConfigRepository providerConfigRepository) {
        this.connectors = connectors;
        this.providerConfigRepository = providerConfigRepository;
    }

    /**
     * Determines the correct connector for the given PaymentMethod from the database.
     * If the database lookup fails or is empty, falls back to traditional supports matching.
     *
     * @param method the payment method (CARD or UPI)
     * @return an Optional containing the supporting PaymentConnector, or empty
     */
    public Optional<PaymentConnector> getRoute(PaymentMethod method) {
        try {
            Optional<ProviderConfig> configOpt = providerConfigRepository.findByPaymentMethodAndIsActiveTrue(method);
            if (configOpt.isPresent()) {
                String providerName = configOpt.get().getProviderName();
                log.info("Resolved dynamic route for {} -> {}", method, providerName);
                return connectors.stream()
                        .filter(connector -> connector.getProviderName().equalsIgnoreCase(providerName))
                        .findFirst();
            }
            log.warn("No active provider configuration found in database for method: {}", method);

        } catch (Exception e) {
            log.error("Failed to fetch provider configuration from database. Falling back to default supports check", e);
        }
        
        // Fallback to traditional supports check
        return connectors.stream()
                .filter(connector -> connector.supports(method))
                .findFirst();
    }
}


