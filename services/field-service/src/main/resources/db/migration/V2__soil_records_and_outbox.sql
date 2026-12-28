CREATE TABLE registry.soil_record (
    id         uuid PRIMARY KEY     DEFAULT gen_random_uuid(),
    field_id   uuid        NOT NULL REFERENCES registry.field (id) ON DELETE CASCADE,
    tested_on  date        NOT NULL,
    source     text        NOT NULL,
    ph         numeric,
    nitrogen   numeric,
    phosphorus numeric,
    potassium  numeric,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (num_nonnulls(ph, nitrogen, phosphorus, potassium) > 0)
);
CREATE INDEX soil_record_latest_idx ON registry.soil_record (field_id, tested_on DESC, created_at DESC);

-- Events waiting for Kafka. Written in the same transaction as the change they describe.
CREATE TABLE registry.outbox (
    id          uuid PRIMARY KEY,
    sequence    bigint GENERATED ALWAYS AS IDENTITY,
    topic       text        NOT NULL,
    message_key text        NOT NULL,
    payload     jsonb       NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    sent_at     timestamptz
);
CREATE INDEX outbox_unsent_idx ON registry.outbox (sequence) WHERE sent_at IS NULL;
