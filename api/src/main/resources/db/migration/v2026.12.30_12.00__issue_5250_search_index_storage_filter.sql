-- Several search services can split the storages of a file type: each records the storages it takes,
-- so the API tells a split of a type from the work done twice, and finds the storages no service takes.
-- storage_min_documents, storage_max_documents: the documents recorded at the last successful indexing, max excluded,
-- no max for no upper bound; storage_include, storage_exclude: a key=value attribute the storages must (not) have;
-- storage_unsized: whether the storages with no documents recorded are taken. No min: a service takes all storages.
ALTER TABLE pipeline.search_index_service ADD COLUMN IF NOT EXISTS storage_min_documents BIGINT;
ALTER TABLE pipeline.search_index_service ADD COLUMN IF NOT EXISTS storage_max_documents BIGINT;
ALTER TABLE pipeline.search_index_service ADD COLUMN IF NOT EXISTS storage_include TEXT;
ALTER TABLE pipeline.search_index_service ADD COLUMN IF NOT EXISTS storage_exclude TEXT;
ALTER TABLE pipeline.search_index_service ADD COLUMN IF NOT EXISTS storage_unsized BOOLEAN;
