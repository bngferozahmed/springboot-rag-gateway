package com.example.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Runs only for requests the security chain already approved. Replaces whatever the client sent with the
 * private app key, and drops the user's Google token so the app never receives it.
 */
@Component
class InternalKeyFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(InternalKeyFilter.class);
    static final String API_KEY_HEADER = "X-API-Key";

    private final AuthProperties props;

    InternalKeyFilter(AuthProperties props) {
        this.props = props;
        if (props.appApiKey().isEmpty()) {
            log.warn("auth.app-api-key is empty: every proxied request will get 503 until it is set");
        }
        if (props.googleClientIds().isEmpty()) {
            log.warn("auth.google-client-ids is empty: every token will be rejected until it is set");
        }
        if (props.allowedEmails().isEmpty()) {
            log.warn("auth.allowed-emails is empty: nobody is allowed to chat until it is set");
        }
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (props.appApiKey().isEmpty()) {
            exchange.getResponse().setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
            return exchange.getResponse().setComplete();
        }
        return chain.filter(exchange.mutate()
                .request(request -> request.headers(headers -> {
                    headers.remove(HttpHeaders.AUTHORIZATION);
                    headers.set(API_KEY_HEADER, props.appApiKey());
                }))
                .build());
    }

    @Override
    public int getOrder() {
        return -1; // before the routing filter, which sends the request on
    }
}
