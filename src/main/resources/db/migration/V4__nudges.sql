-- The morning "time to buy" nudge (ADR-022) is published at most once a day per person.
CREATE TABLE shopping.nudge_sent (
    identity_id uuid NOT NULL,
    kind        text NOT NULL,
    period      text NOT NULL,
    sent_at     timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (identity_id, kind, period)
);
