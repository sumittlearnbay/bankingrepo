package com.banking.lab.springcore;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(BankingLabProperties.class)
public class SpringCoreLabApplication {
    public static void main(String[] args) {
        SpringApplication.run(SpringCoreLabApplication.class, args);
    }
}
