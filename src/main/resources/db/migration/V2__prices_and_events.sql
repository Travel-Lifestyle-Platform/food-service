-- R3: prices and events (ADR-023). Shopping only; Food is untouched.

-- kolkostruva.bg open data, refreshed nightly: the median retail price per product category. The raw files are not kept.
CREATE TABLE shopping.generic_price (
    category int PRIMARY KEY,
    median   numeric(10, 2) NOT NULL,
    sample   text NOT NULL,
    day      date NOT NULL
);

-- Each word of that day's product names → the category it appears in most: how "яйца" finds the egg category.
CREATE TABLE shopping.generic_word (
    word     text PRIMARY KEY,
    category int NOT NULL,
    hits     int NOT NULL
);
CREATE INDEX generic_word_prefix ON shopping.generic_word (word text_pattern_ops);

-- A category the person picked when the name match was wrong (NULL = matched by name).
ALTER TABLE shopping.product ADD COLUMN category int;

-- The person's own price per product name: from a confirmed receipt, or typed in. It wins over the generic price.
CREATE TABLE shopping.price (
    identity_id uuid NOT NULL,
    name_key    text NOT NULL,
    amount      numeric(10, 2) NOT NULL CHECK (amount >= 0),
    currency    char(3) NOT NULL DEFAULT 'EUR',
    source      text NOT NULL CHECK (source IN ('RECEIPT', 'MINE')),
    at          timestamptz NOT NULL,
    PRIMARY KEY (identity_id, name_key)
);

-- Transactional outbox (ADR-023): written with the purchase, sent and deleted by the publisher.
CREATE TABLE shopping.outbox (
    event_id    uuid PRIMARY KEY,
    exchange    text NOT NULL,
    routing_key text NOT NULL,
    body        text NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now()
);
