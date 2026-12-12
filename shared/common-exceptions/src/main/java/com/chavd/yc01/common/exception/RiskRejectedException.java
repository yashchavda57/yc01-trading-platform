package com.chavd.yc01.common.exception;

/** Thrown by order-service when risk-service's pretrade check rejects an order (value cap, halted symbol, or position limit). */
public class RiskRejectedException extends TradingPlatformException {

    public RiskRejectedException(String message) {
        super(message, 403);
    }

    public RiskRejectedException(String message, Throwable cause) {
        super(message, 403, cause);
    }
}
