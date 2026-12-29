-- Compares the live totals of Yala with the situations D1 to D8 in product/demo-data.md of CultivOS-Spec.
-- Every line starts with "ok" or "WRONG". D4 is checked instead of the others while the fifth farmer is there.
WITH expected (situation, area, area_number, crop, farmers, fields, shown) AS (VALUES
    ('D1', 'Tank A',          '21', 'PADDY',      25, 25, true),
    ('D2', 'Tank A',          '21', 'MAIZE',       5,  5, true),
    ('D3', 'Tank A',          '21', 'SESAME',      4,  4, false),
    ('D4', 'Tank A',          '21', 'SESAME',      5,  5, true),
    ('D5', 'Tank H',          '28', NULL,          3,  3, false),
    ('D6', 'Agrarian area B', '12', 'GREEN_GRAM', 12, 12, true),
    ('D6', 'Tank C',          '23', 'GREEN_GRAM',  9,  9, false),
    ('D7', 'District A',      '01', 'SESAME',     10, 10, true),
    ('D8', 'Tank B',          '22', NULL,         15, 27, true),
    ('D8', 'Tank B',          '22', 'GROUNDNUT',   4,  6, false)
), total AS (
    SELECT area_id, crop, season_year, hidden, farmer_count
    FROM cultivation.planting_total JOIN cultivation.totals_run ON id = run_id
    WHERE live AND season = 'YALA'
), planned AS (
    SELECT area.id AS area_id, crop, count(DISTINCT p.owner_id) AS farmers, count(*) AS fields
    FROM cultivation.planting_plan p JOIN cultivation.field_copy f USING (field_id)
    CROSS JOIN LATERAL (VALUES (district_id), (agrarian_area_id), (water_area_id)) AS area (id)
    WHERE season = 'YALA' AND season_year = (SELECT max(season_year) FROM total) AND NOT needs_review
    GROUP BY GROUPING SETS ((area.id, crop), (area.id))
), compared AS (
    SELECT situation, area, coalesce(e.crop, 'all crops') AS crop,
           format('%s farmers, %s fields, %s', e.farmers, e.fields,
                  CASE WHEN shown THEN 'shown' ELSE 'hidden' END) AS wanted,
           format('%s farmers, %s fields, %s', coalesce(p.farmers, 0), coalesce(p.fields, 0),
                  CASE WHEN hidden THEN 'hidden' WHEN farmer_count = p.farmers THEN 'shown'
                       ELSE 'totals not up to date' END) AS found
    FROM expected e
    LEFT JOIN planned p ON p.area_id::text LIKE '%0000' || area_number AND p.crop IS NOT DISTINCT FROM e.crop
    LEFT JOIN total t ON t.area_id = p.area_id AND t.crop IS NOT DISTINCT FROM p.crop
    WHERE (situation = 'D4') = EXISTS (SELECT 1 FROM cultivation.field_copy
                                       WHERE field_id = 'd0000000-0000-4000-8001-000000000999')
)
SELECT format('%-6s%s  %s, %s: %s', CASE WHEN found = wanted THEN 'ok' ELSE 'WRONG' END, situation, area, crop,
              CASE WHEN found = wanted THEN found ELSE found || '. Expected ' || wanted END)
FROM compared
ORDER BY situation, area, crop;
