-- What this service needs to know about a field. field-service owns the original.
CREATE TABLE cultivation.field_copy (
    field_id           uuid PRIMARY KEY,
    owner_id           uuid    NOT NULL,
    area_square_metres numeric NOT NULL,
    district_id        uuid    NOT NULL,
    agrarian_area_id   uuid    NOT NULL,
    water_area_id      uuid,
    field_version      integer NOT NULL
);

-- Kept so that a late event or answer cannot bring a deleted field back.
CREATE TABLE cultivation.deleted_field (
    field_id   uuid PRIMARY KEY,
    deleted_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE cultivation.crop_history (
    field_id    uuid    NOT NULL REFERENCES cultivation.field_copy (field_id) ON DELETE CASCADE,
    season_year integer NOT NULL,
    season      text    NOT NULL,
    crop        text    NOT NULL,
    PRIMARY KEY (field_id, season_year, season, crop)
);

CREATE TABLE cultivation.planting_plan (
    id                 uuid PRIMARY KEY,
    owner_id           uuid        NOT NULL,
    field_id           uuid        NOT NULL REFERENCES cultivation.field_copy (field_id) ON DELETE CASCADE,
    season_year        integer     NOT NULL,
    season             text        NOT NULL,
    crop               text        NOT NULL,
    area_square_metres numeric     NOT NULL CHECK (area_square_metres > 0),
    needs_review       boolean     NOT NULL DEFAULT false,
    version            integer     NOT NULL DEFAULT 0,
    updated_at         timestamptz NOT NULL DEFAULT now(),
    UNIQUE (field_id, season_year, season, crop)
);
CREATE INDEX planting_plan_owner_idx ON cultivation.planting_plan (owner_id, season_year, season);

CREATE TABLE cultivation.consumed_event (
    event_id    uuid PRIMARY KEY,
    consumed_at timestamptz NOT NULL DEFAULT now()
);
