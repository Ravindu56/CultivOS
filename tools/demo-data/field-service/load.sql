-- The fields lie in the water of the Senanayake Samudraya reservoir, at least 200 metres from the shore and the islands
-- drawn on OpenStreetMap, so they are nobody's land. They stand in rows of 20, one every 100 metres. Each is 75 metres
-- wide and as long as its size needs. One degree is 110,448 metres to the east there, and 110,592 to the north.
INSERT INTO registry.field
    (id, owner_id, name, boundary, area_square_metres, land_type, climatic_zone, water_source, district_id,
     agrarian_area_id, water_area_id, created_at, updated_at)
SELECT field_id, owner_id, 'Demo field ' || number,
       ST_MakeEnvelope(west, south, west + 75 / 110448.0, south + square_metres / 75.0 / 110592.0, 4326),
       square_metres, land_type, 'DRY',
       CASE WHEN land_type = 'PADDY_LAND' AND water_area_id IS NOT NULL THEN 'TANK_OR_ANICUT' ELSE 'RAIN' END,
       district_id, agrarian_area_id, water_area_id, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z'
FROM demo_field CROSS JOIN LATERAL (
    SELECT 81.4508 + (number - 1) % 20 * 100 / 110448.0 AS west,
           7.1975 + (number - 1) / 20 * 100 / 110592.0 AS south
) AS corner;
