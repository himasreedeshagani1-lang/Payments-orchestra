package com.is.pmt.orch.config;

import com.is.pmt.orch.model.enumeration.PaymentMethod;
import com.is.pmt.orch.model.entity.ProviderConfig;
import com.is.pmt.orch.repository.ProviderConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * Standard Spring Boot {@link CommandLineRunner} startup utility.
 * Synchronously seeds the H2 database with default provider routing configurations
 * during application initialization if no existing configurations are found.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DatabaseSeeder implements CommandLineRunner {

    private final ProviderConfigRepository providerConfigRepository;

    /**
     * Executes the seeding script synchronously on startup.
     * Inserts CARD mapped to PROVIDER_A and UPI mapped to PROVIDER_B.
     *
     * @param args command line arguments
     * @throws Exception if a database integrity or mapping error occurs
     */
    @Override
    public void run(String... args) throws Exception {
        log.info("Checking if provider configurations need to be seeded...");
        if (providerConfigRepository.count() == 0) {
            log.info("Seeding default provider configurations into the database...");
            
            ProviderConfig cardConfig = ProviderConfig.builder()
                    .paymentMethod(PaymentMethod.CARD)
                    .providerName("PROVIDER_A")
                    .isActive(true)
                    .build();

            ProviderConfig upiConfig = ProviderConfig.builder()
                    .paymentMethod(PaymentMethod.UPI)
                    .providerName("PROVIDER_B")
                    .isActive(true)
                    .build();

            providerConfigRepository.save(cardConfig);
            providerConfigRepository.save(upiConfig);
            
            log.info("Default provider configurations successfully seeded.");
        } else {
            log.info("Provider configurations already exist. Skipping seeding.");
        }
    }
}
