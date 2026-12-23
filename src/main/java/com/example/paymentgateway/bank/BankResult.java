package com.example.paymentgateway.bank;

public record BankResult(boolean approved, String bankReference, String declineReason) {

    public static BankResult approved(String bankReference) {
        return new BankResult(true, bankReference, null);
    }

    public static BankResult declined(String reason) {
        return new BankResult(false, null, reason);
    }
}
