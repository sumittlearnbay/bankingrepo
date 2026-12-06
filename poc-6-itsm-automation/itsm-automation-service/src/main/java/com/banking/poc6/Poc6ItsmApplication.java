package com.banking.poc6;

import com.banking.platform.saga.SagaModels;
import com.banking.platform.saga.SagaRepositories;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@ComponentScan({"com.banking.poc6", "com.banking.platform.saga"})
@EntityScan(basePackageClasses = {Poc6ItsmApplication.class, SagaModels.class})
@EnableJpaRepositories(
        basePackageClasses = {Poc6ItsmApplication.class, SagaRepositories.class},
        considerNestedRepositories = true
)
public class Poc6ItsmApplication {
    public static void main(String[] args) {
        SpringApplication.run(Poc6ItsmApplication.class, args);
    }
}
