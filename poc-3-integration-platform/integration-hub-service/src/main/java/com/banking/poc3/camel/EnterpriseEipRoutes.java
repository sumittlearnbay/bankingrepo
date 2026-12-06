package com.banking.poc3.camel;

import com.banking.platform.messaging.camel.BaseEnterpriseRouteBuilder;
import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Exercises all 28 required Apache Camel DSL methods & EIPs in banking partner integration routes.
 */
@Component
public class EnterpriseEipRoutes extends BaseEnterpriseRouteBuilder {

    public static final List<String> WIRE_TAP_LOG = new CopyOnWriteArrayList<>();
    public static final List<String> DLQ_LOG = new CopyOnWriteArrayList<>();
    public static final List<String> DELIVERED_PARTNERS = new CopyOnWriteArrayList<>();

    public static class TransformationBean {
        public String enrichText(String body) {
            return body + "|TRANSFORMED";
        }
    }

    public static class DynamicPartnerRouter {
        public String route(Exchange ex) {
            if (ex.getProperty("dynDone") != null) return null;
            ex.setProperty("dynDone", true);
            return "direct:partnerTarget";
        }
    }

    @Override
    public void configure() {
        AggregationStrategy concatStrategy = (oldEx, newEx) -> {
            if (oldEx == null) return newEx;
            String prev = oldEx.getIn().getBody(String.class);
            String curr = newEx.getIn().getBody(String.class);
            oldEx.getIn().setBody(prev + ";" + curr);
            return oldEx;
        };

        onException(IllegalArgumentException.class)
                .handled(true)
                .process(e -> DLQ_LOG.add("ON_EXCEPTION_DLQ:" + e.getIn().getBody(String.class)))
                .to("direct:dlqSink");

        // Route 1: from, idempotentConsumer, wireTap, throttle, filter, validate, choice/when/otherwise, marshal/unmarshal, bean, toD, to
        from("direct:partnerInbound")
                .routeId("poc3-main-eip-route")
                .idempotentConsumer(header("messageId"), MemoryIdempotentRepository.memoryIdempotentRepository(500))
                .wireTap("direct:auditTap")
                .throttle(50).timePeriodMillis(1000)
                .filter(header("channel").isNotEqualTo("BLOCKED"))
                .validate(body().isNotNull())
                .choice()
                    .when(header("format").isEqualTo("JSON"))
                        .unmarshal().json(JsonLibrary.Jackson, Map.class)
                        .marshal().json(JsonLibrary.Jackson)
                        .bean(TransformationBean.class, "enrichText")
                        .toD("direct:${header.targetRoute}")
                    .otherwise()
                        .process(e -> {
                            String raw = e.getIn().getBody(String.class);
                            if (raw.contains("<malformed>")) {
                                throw new IllegalArgumentException("Malformed partner XML");
                            }
                            e.getIn().setBody(raw + "|XML_OK");
                        })
                        .to("direct:partnerTarget")
                .end();

        // Route 2: doTry / doCatch / doFinally orchestrating split, aggregate, enrich, multicast, recipientList, routingSlip, dynamicRouter
        from("direct:batchPipeline")
                .routeId("poc3-batch-eip-route")
                .doTry()
                    .to("direct:splitAndEnrich")
                    .to("direct:multicastStep")
                    .to("direct:advancedRouting")
                .doCatch(Exception.class)
                    .to("direct:dlqSink")
                .doFinally()
                    .to("direct:finallySink")
                .end();

        from("direct:splitAndEnrich")
                .split(body().tokenize(","), concatStrategy)
                    .enrich("direct:fxRateEnricher", (orig, res) -> {
                        orig.getIn().setBody(orig.getIn().getBody(String.class) + "@" + res.getIn().getBody(String.class));
                        return orig;
                    })
                .end();

        from("direct:multicastStep")
                .multicast().parallelProcessing()
                    .to("direct:partnerTarget", "direct:auditTap")
                .end();

        from("direct:advancedRouting")
                .setHeader("recipients", constant("direct:partnerTarget"))
                .recipientList(header("recipients"))
                .setHeader("slip", constant("direct:partnerTarget"))
                .routingSlip(header("slip"))
                .dynamicRouter(method(DynamicPartnerRouter.class, "route"));

        from("direct:pollEnrichDemo")
                .pollEnrich("seda:externalBankFeed", 500, (orig, res) -> res != null ? res : orig);

        from("direct:fxRateEnricher").setBody(constant("FX=1.08"));
        from("direct:auditTap").process(e -> WIRE_TAP_LOG.add(e.getIn().getBody(String.class)));
        from("direct:partnerTarget").process(e -> DELIVERED_PARTNERS.add(e.getIn().getBody(String.class)));
        from("direct:dlqSink").process(e -> DLQ_LOG.add("DLQ_SINK:" + e.getIn().getBody(String.class)));
        from("direct:finallySink").process(e -> WIRE_TAP_LOG.add("FINALLY_DONE"));
    }
}
