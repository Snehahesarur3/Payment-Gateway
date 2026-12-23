-- Money is always stored as BIGINT in the smallest unit (paise). Never use floating point for money.

create table merchants (
    id             uuid primary key,
    name           varchar(100) not null,
    api_key        varchar(100) not null unique,
    webhook_url    varchar(500),
    webhook_secret varchar(100) not null,
    created_at     timestamptz  not null default now()
);

create table payments (
    id                 uuid primary key,
    merchant_id        uuid        not null references merchants (id),
    amount             bigint      not null check (amount > 0),
    currency           varchar(3)  not null,
    status             varchar(30) not null,
    customer_reference varchar(64),
    bank_reference     varchar(64),
    failure_reason     varchar(255),
    fee                bigint      not null default 0,
    refunded_amount    bigint      not null default 0 check (refunded_amount >= 0),
    version            bigint      not null default 0,
    created_at         timestamptz not null,
    updated_at         timestamptz not null,
    check (refunded_amount <= amount)          -- the database itself refuses over-refunds
);
create index idx_payments_status_updated on payments (status, updated_at);
create index idx_payments_merchant on payments (merchant_id, created_at);

create table refunds (
    id          uuid primary key,
    payment_id  uuid        not null references payments (id),
    merchant_id uuid        not null references merchants (id),
    amount      bigint      not null check (amount > 0),
    created_at  timestamptz not null
);
create index idx_refunds_payment on refunds (payment_id);

-- One row per (merchant, operation, key). The unique constraint is what makes retries safe.
create table idempotency_records (
    id           uuid primary key,
    merchant_id  uuid        not null references merchants (id),
    scope        varchar(50) not null,
    idem_key     varchar(64) not null,
    request_hash varchar(64) not null,
    resource_id  uuid        not null,
    created_at   timestamptz not null,
    unique (merchant_id, scope, idem_key)
);

-- Double-entry ledger: every transaction_id has debits == credits. Rows are never updated or deleted.
create table ledger_entries (
    id             uuid primary key,
    transaction_id uuid        not null,
    merchant_id    uuid        not null references merchants (id),
    payment_id     uuid        not null references payments (id),
    account        varchar(40) not null,
    direction      varchar(6)  not null check (direction in ('DEBIT', 'CREDIT')),
    amount         bigint      not null check (amount > 0),
    created_at     timestamptz not null
);
create index idx_ledger_merchant_account on ledger_entries (merchant_id, account);
create index idx_ledger_transaction on ledger_entries (transaction_id);

-- Transactional outbox: written in the same DB transaction as the state change, published to Kafka later.
create table outbox_events (
    id           uuid primary key,
    aggregate_id uuid        not null,
    merchant_id  uuid        not null,
    event_type   varchar(50) not null,
    payload      text        not null,
    created_at   timestamptz not null,
    published_at timestamptz
);
create index idx_outbox_unpublished on outbox_events (created_at) where published_at is null;
