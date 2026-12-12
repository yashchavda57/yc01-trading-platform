package com.chavd.yc01.orderservice.service;

import com.chavd.yc01.common.dto.event.OrderPlacedEvent;
import com.chavd.yc01.common.dto.event.OrderStatus;
import com.chavd.yc01.orderservice.dto.OrderResponse;
import com.chavd.yc01.orderservice.dto.PlaceOrderRequest;
import com.chavd.yc01.orderservice.entity.Order;
import com.chavd.yc01.orderservice.entity.OutboxEvent;
import com.chavd.yc01.orderservice.repository.OrderRepository;
import com.chavd.yc01.orderservice.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

/**
 * The actual Order + OutboxEvent write, pulled out into its own bean
 * (rather than a second @Transactional method on OrderService itself)
 * specifically so OrderService.placeOrder can call it as a real
 * cross-bean, proxied call -- @Transactional on a method invoked via
 * `this.` from inside the same class is silently ignored (Spring's
 * well-known self-invocation gap: the AOP transaction proxy is never
 * entered), which would have meant NO transactional guarantee on exactly
 * the write this project's Outbox pattern depends on. Easy to write, easy
 * to miss in review, which is exactly why it's called out here.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderPersistenceService {

    private static final String ORDER_PLACED_TOPIC = "order.placed";

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final IdempotencyService idempotencyService;
    private final JsonMapper jsonMapper;

    @Transactional
    public OrderResponse persist(PlaceOrderRequest request, String idempotencyKey) {
        Order order = Order.builder()
                .id(UUID.randomUUID())
                .userId(request.userId())
                .symbol(request.symbol())
                .side(request.side())
                .orderType(request.orderType())
                .quantity(request.quantity())
                .price(request.price())
                .status(OrderStatus.PENDING)
                .idempotencyKey(idempotencyKey)
                .build();

        try {
            order = orderRepository.save(order);
        } catch (DataIntegrityViolationException e) {
            // Two requests with the same Idempotency-Key raced past the Redis
            // check above at the same time; the DB unique index is the real
            // guarantee. Whoever loses the race reads back the winner's row.
            log.warn("Idempotency key {} collided at the DB constraint, returning the winner's order",
                    idempotencyKey);
            return orderRepository.findByIdempotencyKey(idempotencyKey)
                    .map(OrderResponse::from)
                    .orElseThrow(() -> e);
        }

        order.transitionTo(OrderStatus.PLACED);

        OrderPlacedEvent event = OrderPlacedEvent.builder()
                .orderId(order.getId())
                .userId(order.getUserId())
                .symbol(order.getSymbol())
                .side(order.getSide())
                .orderType(order.getOrderType())
                .quantity(order.getQuantity())
                .price(order.getPrice())
                .timestamp(Instant.now())
                .build();

        OutboxEvent outboxEvent = OutboxEvent.builder()
                .id(UUID.randomUUID())
                .aggregateType("ORDER")
                .aggregateId(order.getId())
                .topic(ORDER_PLACED_TOPIC)
                .partitionKey(order.getSymbol())
                .payload(jsonMapper.writeValueAsString(event))
                .build();
        outboxEventRepository.save(outboxEvent);

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            idempotencyService.remember(idempotencyKey, order.getId());
        }

        return OrderResponse.from(order);
    }
}
