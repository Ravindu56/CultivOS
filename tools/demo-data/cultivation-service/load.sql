INSERT INTO cultivation.field_copy
    (field_id, owner_id, area_square_metres, district_id, agrarian_area_id, water_area_id, field_version)
SELECT field_id, owner_id, square_metres, district_id, agrarian_area_id, water_area_id, 0
FROM demo_field;

-- Each field is planted completely. Whatever today's date is, the current and the next season are among these four.
INSERT INTO cultivation.planting_plan
    (id, owner_id, field_id, season_year, season, crop, area_square_metres, updated_at)
SELECT format('d0000000-%s-4000-%s-%s', season_year, CASE season WHEN 'MAHA' THEN 8002 ELSE 8003 END,
              lpad(number::text, 12, '0'))::uuid,
       owner_id, field_id, season_year, season,
       CASE WHEN season = 'YALA' THEN yala_crop WHEN land_type = 'PADDY_LAND' THEN 'PADDY' ELSE 'MAIZE' END,
       square_metres, '2026-01-01T00:00:00Z'
FROM demo_field CROSS JOIN (
    SELECT season, extract(year FROM now() AT TIME ZONE 'Asia/Colombo')::integer + years AS season_year
    FROM (VALUES ('MAHA', -1), ('YALA', 0), ('MAHA', 0), ('YALA', 1)) AS near (season, years)
) AS seasons;
