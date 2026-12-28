CREATE EXTENSION IF NOT EXISTS postgis WITH SCHEMA public;

CREATE TABLE registry.area (
    id        uuid PRIMARY KEY,
    type      text    NOT NULL,
    name_en   text    NOT NULL,
    name_si   text    NOT NULL,
    name_ta   text    NOT NULL,
    parent_id uuid REFERENCES registry.area (id),
    active    boolean NOT NULL DEFAULT true
);
CREATE INDEX area_type_parent_idx ON registry.area (type, parent_id);

CREATE TABLE registry.field (
    id                 uuid PRIMARY KEY,
    owner_id           uuid                           NOT NULL,
    name               text                           NOT NULL,
    boundary           public.geometry(Polygon, 4326) NOT NULL CHECK (public.ST_IsValid(boundary)),
    area_square_metres double precision               NOT NULL,
    land_type          text                           NOT NULL,
    climatic_zone      text                           NOT NULL,
    water_source       text                           NOT NULL,
    district_id        uuid                           NOT NULL REFERENCES registry.area (id),
    agrarian_area_id   uuid                           NOT NULL REFERENCES registry.area (id),
    water_area_id      uuid REFERENCES registry.area (id),
    tenure             text,
    stated_size_value  numeric,
    stated_size_unit   text,
    version            integer                        NOT NULL DEFAULT 0,
    created_at         timestamptz                    NOT NULL DEFAULT now(),
    updated_at         timestamptz                    NOT NULL DEFAULT now(),
    CHECK ((stated_size_value IS NULL) = (stated_size_unit IS NULL))
);
CREATE INDEX field_owner_created_idx ON registry.field (owner_id, created_at);
CREATE INDEX field_boundary_idx ON registry.field USING gist (boundary);

-- A rough outline drawn by hand, slightly outside the coast. It catches fields drawn in the wrong
-- country or far out at sea. Replace it with an official outline before relying on it for more.
CREATE TABLE registry.country_outline (
    only_row boolean PRIMARY KEY DEFAULT true CHECK (only_row),
    outline  public.geometry(Polygon, 4326) NOT NULL
);
INSERT INTO registry.country_outline (outline) VALUES (public.ST_GeomFromText('POLYGON((
    79.60 9.15, 79.55 9.45, 79.75 9.75, 80.10 9.90, 80.30 9.90, 80.55 9.60, 80.95 9.25, 81.00 9.05,
    81.35 8.65, 81.45 8.45, 81.65 8.05, 81.80 7.75, 81.95 7.30, 81.95 6.90, 81.90 6.60, 81.75 6.35,
    81.30 6.10, 80.95 5.95, 80.60 5.85, 80.15 5.92, 79.95 6.30, 79.80 6.80, 79.75 7.20, 79.70 7.60,
    79.60 8.00, 79.60 8.40, 79.70 8.70, 79.60 9.15))', 4326));
