package com.banking.poc5;

import com.banking.platform.saga.SagaModels;
import com.banking.platform.saga.SagaRepositories;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@ComponentScan({"com.banking.poc5", "com.banking.platform.saga"})
@EntityScan(basePackageClasses = {Poc5FraudApplication.class, SagaModels.class})
@EnableJpaRepositories(
        basePackageClasses = {Poc5FraudApplication.class, SagaRepositories.class},
        considerNestedRepositories = true
)
public class Poc5FraudApplication {
    public static void main(String[] args) {
        SpringApplication.run(Poc5FraudApplication.class, args);
    }
}
