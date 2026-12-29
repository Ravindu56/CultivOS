-- D4: one more farmer plans sesame under Tank A, as the test farmer does during the demo.
INSERT INTO cultivation.field_copy
    (field_id, owner_id, area_square_metres, district_id, agrarian_area_id, water_area_id, field_version)
VALUES ('d0000000-0000-4000-8001-000000000999', 'd0000000-0000-4000-8000-000000000999', 5000,
        'a0000000-0000-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000011',
        'a0000000-0000-4000-8000-000000000021', 0);

INSERT INTO cultivation.planting_plan (id, owner_id, field_id, season_year, season, crop, area_square_metres)
SELECT 'd0000000-0000-4000-8003-000000000999', 'd0000000-0000-4000-8000-000000000999',
       'd0000000-0000-4000-8001-000000000999', max(season_year), 'YALA', 'SESAME', 5000
FROM cultivation.planting_total JOIN cultivation.totals_run ON id = run_id
WHERE live AND season = 'YALA';
