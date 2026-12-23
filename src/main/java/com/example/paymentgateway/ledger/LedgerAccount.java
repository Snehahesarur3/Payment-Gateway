package com.example.paymentgateway.ledger;

public enum LedgerAccount {
    /** Asset: money the bank owes / has settled to the platform. */
    BANK_SETTLEMENT,
    /** Liability: money the platform owes the merchant. */
    MERCHANT_PAYABLE,
    /** Revenue: the platform's fee. */
    PLATFORM_FEE_REVENUE
}
