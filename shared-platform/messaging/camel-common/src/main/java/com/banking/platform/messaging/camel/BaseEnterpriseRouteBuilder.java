package com.banking.platform.messaging.camel;

import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;

public abstract class BaseEnterpriseRouteBuilder extends RouteBuilder {

    protected void configureStandardDlq(String dlqEndpointUri) {
        errorHandler(deadLetterChannel(dlqEndpointUri)
                .maximumRedeliveries(2)
                .redeliveryDelay(100)
                .retryAttemptedLogLevel(LoggingLevel.WARN)
                .useOriginalMessage());
    }
}
