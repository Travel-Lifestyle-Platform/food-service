-- Two Products in one database, one schema each, no foreign keys across them: Shopping can move to its own service (ADR-019).

-- One row per product a person has ever put on the list; adding the same name again reactivates it.
CREATE TABLE shopping.product (
    product_id    uuid PRIMARY KEY DEFAULT uuidv7(),
    identity_id   uuid NOT NULL,
    name          text NOT NULL CHECK (length(name) BETWEEN 1 AND 100),
    name_key      text NOT NULL,
    on_list       boolean NOT NULL DEFAULT true,
    note          text CHECK (length(note) <= 200),
    for_recipe    boolean NOT NULL DEFAULT false,
    snoozed_until timestamptz,
    created_at    timestamptz NOT NULL DEFAULT now(),
    UNIQUE (identity_id, name_key)
);

CREATE TABLE shopping.purchase (
    purchase_id uuid PRIMARY KEY DEFAULT uuidv7(),
    product_id  uuid NOT NULL REFERENCES shopping.product ON DELETE CASCADE,
    identity_id uuid NOT NULL,
    bought_at   timestamptz NOT NULL DEFAULT now(),
    for_recipe  boolean NOT NULL DEFAULT false
);
CREATE INDEX purchase_by_person ON shopping.purchase (identity_id, product_id, bought_at DESC);

CREATE TABLE kitchen.recipe (
    recipe_id   uuid PRIMARY KEY DEFAULT uuidv7(),
    identity_id uuid NOT NULL,
    name        text NOT NULL CHECK (length(name) BETWEEN 1 AND 100),
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX recipe_by_person ON kitchen.recipe (identity_id);

-- Ingredients point to Shopping products by name only (same normalised key), never by id.
CREATE TABLE kitchen.ingredient (
    recipe_id uuid NOT NULL REFERENCES kitchen.recipe ON DELETE CASCADE,
    position  int NOT NULL,
    name      text NOT NULL CHECK (length(name) BETWEEN 1 AND 100),
    name_key  text NOT NULL,
    amount    text CHECK (length(amount) <= 50),
    PRIMARY KEY (recipe_id, position)
);

-- "Cooked" takes each ingredient one level down in the fridge until the product is bought again.
CREATE TABLE kitchen.used (
    identity_id uuid NOT NULL,
    name_key    text NOT NULL,
    used_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX used_by_person ON kitchen.used (identity_id, name_key, used_at);
