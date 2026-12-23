# Payment Gateway (Razorpay-style)

<img width="959" alt="Merchant dashboard" src="https://github.com/user-attachments/assets/4853714f-f358-44ea-9600-cc2a52bde6ed" />

<img width="959" alt="Payment lifecycle" src="https://github.com/user-attachments/assets/62ed855c-d5dd-4642-8a2e-571aca476db9" />

A payment gateway backend built with **Java 21, Spring Boot 4, PostgreSQL and Kafka**, focused on the two guarantees real gateways care about:

1. **Never charge a customer twice** (idempotency keys, row locks, DB constraints)
2. **Never lose a payment** (PENDING state + reconciliation, transactional outbox, at-least-once webhooks)

## Features
- Merchant API authenticated with API keys
- Payment **state machine**: `CREATED → AUTHORIZED → CAPTURED → PARTIALLY_REFUNDED → REFUNDED`, plus `PENDING` and `FAILED`
- **Idempotency keys** on payment creation and refunds (safe client retries, race-safe through a unique constraint)
- Mock bank with success, decline, **timeout after deduction** and lost-request scenarios
- **Reconciliation job** that resolves payments stuck after bank timeouts
- **Double-entry ledger** with balanced transactions and a platform fee
- **Transactional outbox → Kafka**, so events are never lost or sent for rolled-back changes
- **Webhooks** signed with HMAC-SHA256, with **non-blocking retries** (retry topics, exponential backoff) and a **dead letter topic**
- Flyway migrations, RFC 7807 errors

## Architecture
```
Merchant ──X-Api-Key──> PaymentController ──> PaymentService
                                                │  tx1: payment(CREATED) + idempotency record
                                                │  bank call (outside any transaction)
                                                │  tx2: state change + ledger entries + outbox row
                                                ▼
                                           PostgreSQL ◄── ReconciliationJob (fixes PENDING/CREATED)
                                                │
                              OutboxPublisher (poll, FOR UPDATE SKIP LOCKED)
                                                ▼
                                    Kafka: payment-events ──> WebhookDispatcher ──HMAC──> merchant URL
                                         │ on failure
                                         ├─> payment-events-retry-0..n  (2s, 4s, 8s, ...)
                                         └─> payment-events-dlt
```

## Run locally
```bash
docker compose up -d          # PostgreSQL + Kafka
mvn spring-boot:run           # starts on :8080, Flyway creates tables and a demo merchant
```
Demo merchant API key: `key_test_demo_123` (local testing only).
Its webhooks go to the built-in `/demo/webhooks` receiver, which fails 30% of deliveries on purpose so you can watch retries in the logs.

## API
| Method | Endpoint | Headers |
|---|---|---|
| POST | `/v1/payments` | `X-Api-Key`, `Idempotency-Key` |
| GET | `/v1/payments/{id}` | `X-Api-Key` |
| POST | `/v1/payments/{id}/capture` | `X-Api-Key` |
| POST | `/v1/payments/{id}/refunds` | `X-Api-Key`, `Idempotency-Key` |
| GET | `/v1/merchants/me/balance` | `X-Api-Key` |

Amounts are in **paise** (₹500 = `50000`). Test tokens: `tok_success`, `tok_declined`, `tok_timeout`, `tok_lost`.
`requests.http` has ready-made requests (IntelliJ HTTP Client / VS Code REST Client).

## Scenarios to try
| # | Scenario | What you should see |
|---|---|---|
| 1 | Pay with `tok_success`, capture, check balance | `AUTHORIZED → CAPTURED`, balance = amount − 2% fee, `ledgerBalanced: true` |
| 2 | Send the **same request twice with the same Idempotency-Key** | One payment only; second response has `Idempotent-Replayed: true` |
| 3 | Same key, **different amount** | `422`: key already used with a different request |
| 4 | Pay with `tok_declined` | `FAILED` with reason |
| 5 | Pay with `tok_timeout` | `PENDING` at first, `AUTHORIZED` about 30s later (reconciliation found the bank deducted the money) |
| 6 | Pay with `tok_lost` | `PENDING`, then `FAILED` (bank never got it, so no money moved) |
| 7 | Refund more than the amount, or refund an uncaptured payment | `400` / `409` |
| 8 | Two partial refunds, then a third that exceeds the rest | First two succeed; third is rejected |
| 9 | Watch the logs | `[merchant] Simulating a server error...`, then a successful retry |
