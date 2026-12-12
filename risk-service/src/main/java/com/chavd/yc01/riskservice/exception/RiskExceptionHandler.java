package com.chavd.yc01.riskservice.exception;

import com.chavd.yc01.common.dto.ApiResponse;
import com.chavd.yc01.common.exception.TradingPlatformException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Same shape as order-service's OrderExceptionHandler, kept consistent across services even though RiskCheckService itself never throws TradingPlatformException today -- /check reports rejection as data (RiskCheckResponse.approved=false), not as an HTTP error. */
@RestControllerAdvice
public class RiskExceptionHandler {

    @ExceptionHandler(TradingPlatformException.class)
    public ResponseEntity<ApiResponse<Void>> handleTradingPlatformException(TradingPlatformException e) {
        return ResponseEntity.status(e.getStatusCode()).body(ApiResponse.error(e.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidationException(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .orElse("Validation failed");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiResponse.error(message));
    }
}
