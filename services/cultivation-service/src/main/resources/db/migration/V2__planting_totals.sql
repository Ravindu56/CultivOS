CREATE TABLE cultivation.totals_run (
    id          uuid PRIMARY KEY,
    finished_at timestamptz NOT NULL,
    live        boolean     NOT NULL
);
CREATE UNIQUE INDEX totals_run_one_live_idx ON cultivation.totals_run (live) WHERE live;

-- No area: the whole country. No crop: the number of farmers with any plan.
-- A hidden row has no numbers, so not even a mistake in a query can show them.
CREATE TABLE cultivation.planting_total (
    run_id       uuid    NOT NULL REFERENCES cultivation.totals_run (id) ON DELETE CASCADE,
    area_id      uuid,
    season_year  integer NOT NULL,
    season       text    NOT NULL,
    crop         text,
    farmer_count integer CHECK (farmer_count >= 5),
    hectares     bigint,
    hidden       boolean NOT NULL,
    CHECK (CASE WHEN hidden THEN farmer_count IS NULL AND hectares IS NULL ELSE farmer_count IS NOT NULL END),
    UNIQUE NULLS NOT DISTINCT (run_id, area_id, season_year, season, crop)
);
