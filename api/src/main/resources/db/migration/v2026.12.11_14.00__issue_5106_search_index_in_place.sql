-- The search services update the file index of a storage in place: what they need for it.
-- index_name, mapping_hash: the index behind the storage's alias, and the hash of the mapping it was built with;
-- a storage is indexed in place only into the index recorded here, with the same mapping, otherwise rebuilt.
-- pass_started, listing_position: the start of the pass not finished yet, and where its listing got, so that a
-- pass interrupted by a restart goes on, and deletes in the end the documents of the files gone since it started.
ALTER TABLE pipeline.search_index_storage_status ADD COLUMN IF NOT EXISTS index_name TEXT;
ALTER TABLE pipeline.search_index_storage_status ADD COLUMN IF NOT EXISTS mapping_hash TEXT;
ALTER TABLE pipeline.search_index_storage_status ADD COLUMN IF NOT EXISTS pass_started TIMESTAMP WITH TIME ZONE;
ALTER TABLE pipeline.search_index_storage_status ADD COLUMN IF NOT EXISTS listing_position TEXT;
