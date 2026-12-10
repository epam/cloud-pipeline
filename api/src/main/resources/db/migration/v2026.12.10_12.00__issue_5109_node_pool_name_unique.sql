-- pipeline.node_pool.name identifies a pool to `pipe run --pool <NAME>`, so it has to be unique.
-- A blank name is no name: normalise it to NULL, which a unique index permits any number of.
UPDATE pipeline.node_pool SET name = NULL WHERE btrim(name) = '';

-- Rename every duplicate but the first (by id) of each name, before the constraint below can reject it.
-- The suffix is checked against names already in use, since <name>_<id> can itself be taken.
DO $$
DECLARE
    duplicate RECORD;
    candidate TEXT;
    attempt INT;
BEGIN
    FOR duplicate IN
        SELECT id, name
        FROM (SELECT id,
                     name,
                     row_number() OVER (PARTITION BY name ORDER BY id) AS position
              FROM pipeline.node_pool
              WHERE name IS NOT NULL) AS ranked
        WHERE position > 1
    LOOP
        attempt := 0;
        candidate := duplicate.name || '_' || duplicate.id;
        WHILE EXISTS (SELECT 1 FROM pipeline.node_pool WHERE name = candidate) LOOP
            attempt := attempt + 1;
            candidate := duplicate.name || '_' || duplicate.id || '_' || attempt;
        END LOOP;
        UPDATE pipeline.node_pool SET name = candidate WHERE id = duplicate.id;
    END LOOP;
END $$;

ALTER TABLE pipeline.node_pool
    ADD CONSTRAINT node_pool_name_unique UNIQUE (name);
