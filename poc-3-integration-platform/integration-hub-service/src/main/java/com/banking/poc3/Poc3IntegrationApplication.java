package com.banking.poc3;

import com.banking.platform.saga.SagaModels;
import com.banking.platform.saga.SagaRepositories;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.integration.config.EnableIntegration;
import org.springframework.messaging.MessageChannel;

@SpringBootApplication
@EnableIntegration
@ComponentScan({"com.banking.poc3", "com.banking.platform.saga"})
@EntityScan(basePackageClasses = {Poc3IntegrationApplication.class, SagaModels.class})
@EnableJpaRepositories(
        basePackageClasses = {Poc3IntegrationApplication.class, SagaRepositories.class},
        considerNestedRepositories = true
)
public class Poc3IntegrationApplication {
    public static void main(String[] args) {
        SpringApplication.run(Poc3IntegrationApplication.class, args);
    }

    @Bean
    public MessageChannel partnerInboundChannel() {
        return new DirectChannel();
    }
}
