-- Invented farmers and their fields, the same on every run. Both load.sql files read them from demo_field.
-- Change farmers, crops and sizes here, then run `demo-data load` and `demo-data check`. The situations D1 to D8
-- must stay as described in product/demo-data.md of CultivOS-Spec.
--
-- Areas are the last digits of the IDs in field-service's db/areas.csv: 11 to 14 are the agrarian areas A to D,
-- 21 to 28 the tanks A to H.
CREATE TEMPORARY TABLE demo_field ON COMMIT DROP AS
SELECT number,
       ('d0000000-0000-4000-8001-' || lpad(number::text, 12, '0'))::uuid AS field_id,
       ('d0000000-0000-4000-8000-' || lpad(farmer::text, 12, '0'))::uuid AS owner_id,
       ('a0000000-0000-4000-8000-00000000000' || CASE WHEN agrarian_area < 13 THEN 1 ELSE 2 END)::uuid AS district_id,
       ('a0000000-0000-4000-8000-0000000000' || agrarian_area)::uuid AS agrarian_area_id,
       ('a0000000-0000-4000-8000-0000000000' || tank)::uuid AS water_area_id,
       land_type, yala_crop, square_metres
FROM (
    SELECT row_number() OVER (ORDER BY line, farmer) AS number, farmer, groups.*
    FROM (VALUES
        -- line, farmers from and to, agrarian area, tank, land, crop in Yala, square metres
        ( 1,   1,  25, 11, 21, 'PADDY_LAND', 'PADDY',      6000), -- D1: most farmers
        ( 2,   1,   5, 11, 21, 'HIGHLAND',   'MAIZE',      4000), -- D2: exactly five
        ( 3,   6,   9, 11, 21, 'HIGHLAND',   'SESAME',     5000), -- D3: only four. D4: a fifth joins them
        ( 4,  26,  40, 11, 22, 'PADDY_LAND', 'PADDY',      5000), -- D8: 15 farmers with 27 fields
        ( 5,  26,  31, 11, 22, 'HIGHLAND',   'CHILLI',     2000),
        ( 6,  32,  35, 11, 22, 'HIGHLAND',   'GROUNDNUT',  3000), -- D8: six fields, but four farmers
        ( 7,  32,  33, 11, 22, 'HIGHLAND',   'GROUNDNUT',  3000),
        ( 8,  41,  53, 12, 23, 'PADDY_LAND', 'PADDY',      6000),
        ( 9,  54,  62, 12, 23, 'PADDY_LAND', 'GREEN_GRAM', 4000), -- D6: hidden, because of line 12
        (10,  41,  46, 12, 23, 'HIGHLAND',   'SESAME',     5000), -- D7: with line 3, enough for the district
        (11,  63,  67, 12, 24, 'PADDY_LAND', 'PADDY',      5000),
        (12,  68,  70, 12, 24, 'PADDY_LAND', 'GREEN_GRAM', 4000), -- D6: agrarian area B minus Tank C would show them
        (13,  71,  78, 13, 25, 'PADDY_LAND', 'PADDY',      6000),
        (14,  79,  84, 13, 25, 'PADDY_LAND', 'BIG_ONION',  3000),
        (15,  85,  89, 13, 26, 'PADDY_LAND', 'PADDY',      5000),
        (16,  90,  94, 13, 26, 'HIGHLAND',   'TOMATO',     2000),
        (17,  95, 105, 14, 27, 'PADDY_LAND', 'PADDY',      6000),
        (18, 104, 111, 14, 27, 'HIGHLAND',   'SESAME',     5000),
        (19, 112, 114, 14, 28, 'PADDY_LAND', 'PADDY',      5000), -- D5: nobody else plans under Tank H
        -- Without a tank. Together with Tank H they are more than four, so Tank G can be shown.
        (20, 115, 120, 14, NULL, 'HIGHLAND',   'COWPEA',   4000),
        (21, 115, 120, 14, NULL, 'HIGHLAND',   'MAIZE',    4000),
        (22, 115, 119, 14, NULL, 'PADDY_LAND', 'PADDY',    5000)
    ) AS groups (line, first, last, agrarian_area, tank, land_type, yala_crop, square_metres)
    CROSS JOIN LATERAL generate_series(first, last) AS farmer
) AS field;
