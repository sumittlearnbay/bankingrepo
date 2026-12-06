package com.banking.poc1;

import com.banking.platform.saga.SagaModels;
import com.banking.platform.saga.SagaRepositories;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@ComponentScan({"com.banking.poc1", "com.banking.platform.saga"})
@EntityScan(basePackageClasses = {Poc1AccountApplication.class, SagaModels.class})
@EnableJpaRepositories(
        basePackageClasses = {Poc1AccountApplication.class, SagaRepositories.class},
        considerNestedRepositories = true
)
public class Poc1AccountApplication {
    public static void main(String[] args) {
        SpringApplication.run(Poc1AccountApplication.class, args);
    }
}
