package com.chavd.yc01.orderservice.service;

import com.chavd.yc01.common.dto.event.OrderStatus;
import com.chavd.yc01.common.dto.event.OrderType;
import com.chavd.yc01.common.exception.ResourceNotFoundException;
import com.chavd.yc01.common.exception.ValidationException;
import com.chavd.yc01.orderservice.client.RiskClient;
import com.chavd.yc01.orderservice.dto.OrderResponse;
import com.chavd.yc01.orderservice.dto.PlaceOrderRequest;
import com.chavd.yc01.orderservice.entity.Order;
import com.chavd.yc01.orderservice.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

/**
 * Owns the write side of the order lifecycle: place and cancel. placeOrder
 * itself is deliberately NOT @Transactional -- it's an orchestrator that
 * does an idempotency lookup, basic validation, then the synchronous
 * pretrade risk check, and only delegates to OrderPersistenceService
 * (a separate bean, see its javadoc for why) for the actual transactional
 * Order + OutboxEvent write. A synchronous call to another service has no
 * business holding a DB transaction/connection open while it waits on the
 * network.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Set<OrderType> PRICED_ORDER_TYPES =
            Set.of(OrderType.LIMIT, OrderType.STOP_LOSS, OrderType.STOP_LIMIT, OrderType.GTC);

    private final OrderRepository orderRepository;
    private final IdempotencyService idempotencyService;
    private final RiskClient riskClient;
    private final OrderPersistenceService orderPersistenceService;

    public OrderResponse placeOrder(PlaceOrderRequest request, String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var cached = idempotencyService.findExistingOrderId(idempotencyKey)
                    .flatMap(orderRepository::findById);
            if (cached.isPresent()) {
                log.info("Idempotent replay for key {}, returning existing order {}",
                        idempotencyKey, cached.get().getId());
                return OrderResponse.from(cached.get());
            }
        }

        if (PRICED_ORDER_TYPES.contains(request.orderType()) && request.price() == null) {
            throw new ValidationException(request.orderType() + " orders require a price");
        }

        // RiskClient throws RiskRejectedException on rejection (caught by
        // OrderExceptionHandler -> 4xx) -- nothing is ever written to
        // orders/outbox_events for a rejected order.
        riskClient.checkOrFail(request);

        return orderPersistenceService.persist(request, idempotencyKey);
    }

    @Transactional
    public OrderResponse cancelOrder(UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("No such order: " + orderId));
        try {
            order.transitionTo(OrderStatus.CANCELLED);
        } catch (IllegalStateException e) {
            throw new ValidationException(e.getMessage());
        }
        return OrderResponse.from(order);
    }
}
