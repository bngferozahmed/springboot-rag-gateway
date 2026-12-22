package com.example.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

/**
 * The only door to the chat app. Anything not listed here gets a 404 from the gateway and never
 * reaches the app (allow-list, not deny-list).
 */
@Configuration
class GatewayRoutes {

    /** A chat message is a few sentences; 16 KB is generous and stops oversized junk early. */
    static final DataSize MAX_REQUEST_BODY = DataSize.ofKilobytes(16);

    @Bean
    RouteLocator routes(RouteLocatorBuilder builder, @Value("${app.upstream}") String upstream) {
        return builder.routes()
                .route("chat", r -> r.path("/chat", "/chat/**")
                        .filters(f -> f.setRequestSize(MAX_REQUEST_BODY))
                        .uri(upstream))
                .build();
    }
}
