package com.kawa.filter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Reserve each approved write durably before forwarding it to a Trip service. */
@Component
public class ApprovalIdempotencyFilter implements GlobalFilter, Ordered {
    private static final String HEADER = "Idempotency-Key";
    private static final String PROOF = "X-Approval-Dispatch";
    private final ApprovalDispatchLedger ledger;

    public ApprovalIdempotencyFilter(@Value("${trip.approval.jdbc-url:}") String url,
                                     @Value("${trip.approval.jdbc-user:}") String user,
                                     @Value("${trip.approval.jdbc-password:}") String password) {
        this.ledger = new ApprovalDispatchLedger(url, user, password);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String key = exchange.getRequest().getHeaders().getFirst(HEADER);
        if (key == null || !"POST".equals(exchange.getRequest().getMethodValue())) {
            return chain.filter(exchange);
        }
        String token = exchange.getRequest().getHeaders().getFirst("token");
        if (token == null || token.trim().isEmpty()) return error(exchange, HttpStatus.UNAUTHORIZED, "需要登录");
        try {
            if (!UUID.fromString(key).toString().equals(key)) throw new IllegalArgumentException("invalid UUID");
        } catch (IllegalArgumentException e) {
            return error(exchange, HttpStatus.BAD_REQUEST, "审批键无效");
        }
        return Mono.fromCallable(() -> ledger.reserve(key))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorReturn(ApprovalDispatchLedger.Reservation.UNAVAILABLE)
                .flatMap(reservation -> {
                    if (reservation == ApprovalDispatchLedger.Reservation.DUPLICATE) {
                        return error(exchange, HttpStatus.CONFLICT, "此审批已登记，请核对原请求结果");
                    }
                    if (reservation == ApprovalDispatchLedger.Reservation.UNAVAILABLE) {
                        return error(exchange, HttpStatus.SERVICE_UNAVAILABLE, "审批去重数据库不可用");
                    }
                    exchange.getResponse().getHeaders().set(PROOF, key);
                    return chain.filter(exchange);
                });
    }

    private Mono<Void> error(ServerWebExchange exchange, HttpStatus status, String message) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes = ("{\"code\":" + status.value() + ",\"msg\":\"" + message + "\"}").getBytes(StandardCharsets.UTF_8);
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(bytes)));
    }

    @Bean
    HttpClientCustomizer approvalNoTransportRetry() {
        return client -> client.disableRetry(true);
    }

    @Override
    public int getOrder() {
        return -90; // After GatewayAuthFilter and before routing.
    }
}
