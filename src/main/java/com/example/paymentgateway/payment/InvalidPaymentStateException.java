package com.example.paymentgateway.payment;

public class InvalidPaymentStateException extends RuntimeException {

    public InvalidPaymentStateException(PaymentStatus from, PaymentStatus to) {
        super("Payment cannot move from " + from + " to " + to);
    }

    public InvalidPaymentStateException(String message) {
        super(message);
    }
}
