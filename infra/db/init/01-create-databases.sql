-- CultivOS local dev: one database per service, one schema per module inside it.
-- Runs automatically on first Postgres container boot (docker-entrypoint-initdb.d).
-- Existing volumes are not changed; reset the volume to apply edits to this file.

CREATE DATABASE cultivos_identity;
CREATE DATABASE cultivos_field;
CREATE DATABASE cultivos_ai_crop;
CREATE DATABASE cultivos_cultivation;
CREATE DATABASE cultivos_marketplace;

-- PostGIS where spatial data lives
\c cultivos_field
CREATE EXTENSION IF NOT EXISTS postgis;
