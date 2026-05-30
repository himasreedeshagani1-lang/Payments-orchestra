package com.is.pmt.orch;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.mockito.Mockito;

/**
 * Basic context loads test that runs cleanly in a 100% Java environment 
 * using H2 database and a mock Redis connection factory (no Docker required).
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"
})
class PaymentOrchestraApplicationTests {

    @Test
    void contextLoads() {
    }

    @org.springframework.boot.test.context.TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        public ReactiveRedisConnectionFactory reactiveRedisConnectionFactory() {
            return Mockito.mock(ReactiveRedisConnectionFactory.class);
        }

        @Bean
        @Primary
        public ReactiveStringRedisTemplate reactiveStringRedisTemplate() {
            return Mockito.mock(ReactiveStringRedisTemplate.class);
        }
    }
}
