-- The plans of a field go with it.
DELETE FROM cultivation.field_copy WHERE field_id::text LIKE 'd0000000-%';
