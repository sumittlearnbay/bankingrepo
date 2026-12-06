package com.banking.poc2;

import com.banking.platform.saga.SagaModels;
import com.banking.platform.saga.SagaRepositories;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@ComponentScan({"com.banking.poc2", "com.banking.platform.saga"})
@EntityScan(basePackageClasses = {Poc2PaymentApplication.class, SagaModels.class})
@EnableJpaRepositories(
        basePackageClasses = {Poc2PaymentApplication.class, SagaRepositories.class},
        considerNestedRepositories = true
)
public class Poc2PaymentApplication {
    public static void main(String[] args) {
        SpringApplication.run(Poc2PaymentApplication.class, args);
    }
}
