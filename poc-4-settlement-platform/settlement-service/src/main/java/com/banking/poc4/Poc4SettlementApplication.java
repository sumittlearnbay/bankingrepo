package com.banking.poc4;

import com.banking.platform.saga.SagaModels;
import com.banking.platform.saga.SagaRepositories;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@ComponentScan({"com.banking.poc4", "com.banking.platform.saga"})
@EntityScan(basePackageClasses = {Poc4SettlementApplication.class, SagaModels.class})
@EnableJpaRepositories(
        basePackageClasses = {Poc4SettlementApplication.class, SagaRepositories.class},
        considerNestedRepositories = true
)
public class Poc4SettlementApplication {
    public static void main(String[] args) {
        SpringApplication.run(Poc4SettlementApplication.class, args);
    }
}
