-- E13 / ADR-025: Shopping and Food belong to a household, not a person. Finance is not affected.
-- A person's first household has the person's own id, so every existing row keeps its value: only the column is renamed.
CREATE SCHEMA IF NOT EXISTS household;

CREATE TABLE household.household (
    household_id uuid PRIMARY KEY,
    created_at   timestamptz NOT NULL DEFAULT now()
);

-- One household per person. The name is the one identity-service shows, kept to say who added or bought something.
CREATE TABLE household.member (
    identity_id  uuid PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES household.household ON DELETE CASCADE,
    display_name text CHECK (length(display_name) <= 100),
    joined_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX member_by_household ON household.member (household_id);

-- A pending invitation; the email is kept only until it is accepted, declined, cancelled or expired.
CREATE TABLE household.invite (
    invite_id    uuid PRIMARY KEY DEFAULT uuidv7(),
    household_id uuid NOT NULL REFERENCES household.household ON DELETE CASCADE,
    email        text NOT NULL CHECK (length(email) BETWEEN 3 AND 254),
    invited_by   uuid NOT NULL,
    expires_at   timestamptz NOT NULL,
    UNIQUE (household_id, email)
);
CREATE INDEX invite_by_email ON household.invite (email);

INSERT INTO household.household (household_id)
SELECT identity_id FROM shopping.product UNION SELECT identity_id FROM shopping.price
UNION SELECT identity_id FROM kitchen.recipe UNION SELECT identity_id FROM kitchen.used;
INSERT INTO household.member (identity_id, household_id) SELECT household_id, household_id FROM household.household;

ALTER TABLE shopping.product RENAME COLUMN identity_id TO household_id;
ALTER TABLE shopping.price RENAME COLUMN identity_id TO household_id;
ALTER TABLE kitchen.recipe RENAME COLUMN identity_id TO household_id;
ALTER TABLE kitchen.used RENAME COLUMN identity_id TO household_id;
-- Who put it on the list (NULL for rows from before households); purchase.identity_id stays the buyer.
ALTER TABLE shopping.product ADD COLUMN added_by uuid;
CREATE INDEX purchase_by_product ON shopping.purchase (product_id, bought_at DESC);
