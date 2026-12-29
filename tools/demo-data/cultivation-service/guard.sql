-- Demo farmers have IDs that start with d0000000. The other pattern is that of the test users in Keycloak.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM cultivation.field_copy WHERE owner_id::text NOT LIKE 'd0000000-%'
                                                      AND owner_id::text NOT LIKE '00000000-0000-4000-8000-%') THEN
        RAISE EXCEPTION 'cultivation-service has fields of other farmers. Use demo data in a development database only';
    END IF;
END $$;
