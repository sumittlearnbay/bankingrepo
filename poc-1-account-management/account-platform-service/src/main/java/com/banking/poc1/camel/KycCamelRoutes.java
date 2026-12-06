package com.banking.poc1.camel;

import com.banking.platform.messaging.camel.BaseEnterpriseRouteBuilder;
import org.springframework.stereotype.Component;

import java.util.concurrent.Semaphore;

@Component
public class KycCamelRoutes extends BaseEnterpriseRouteBuilder {

    // Semaphore limits concurrent calls to scarce external KYC provider
    private final Semaphore kycPermits = new Semaphore(5, true);

    @Override
    public void configure() {
        configureStandardDlq("log:poc1-kyc-dlq?level=ERROR");

        from("direct:kycVerify")
                .routeId("poc1-kyc-verification-route")
                .process(exchange -> {
                    kycPermits.acquire();
                    try {
                        String email = exchange.getIn().getBody(String.class);
                        boolean approved = email != null && !email.contains("sanctioned");
                        exchange.getIn().setBody(approved ? "VERIFIED" : "REJECTED");
                    } finally {
                        kycPermits.release();
                    }
                });
    }
}
