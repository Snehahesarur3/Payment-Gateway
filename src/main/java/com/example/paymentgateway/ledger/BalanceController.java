package com.example.paymentgateway.ledger;

import com.example.paymentgateway.merchant.ApiKeyAuthFilter;
import com.example.paymentgateway.merchant.Merchant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class BalanceController {

    private final LedgerService ledgerService;

    public BalanceController(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @GetMapping("/v1/merchants/me/balance")
    public BalanceResponse balance(@RequestAttribute(ApiKeyAuthFilter.MERCHANT_ATTRIBUTE) Merchant merchant) {
        return new BalanceResponse(merchant.getId(),
                ledgerService.merchantPayableBalance(merchant.getId()),
                "INR",
                ledgerService.isBalanced(merchant.getId()));
    }

    public record BalanceResponse(UUID merchantId, long payableBalance, String currency, boolean ledgerBalanced) {
    }
}
