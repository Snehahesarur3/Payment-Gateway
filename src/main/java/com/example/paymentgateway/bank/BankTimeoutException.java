package com.example.paymentgateway.bank;

public class BankTimeoutException extends RuntimeException {

    public BankTimeoutException(String message) {
        super(message);
    }
}
