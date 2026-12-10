-- The search services read the storages requested for reindexing before each storage they index.
CREATE INDEX IF NOT EXISTS search_index_storage_status_reindex_requested_idx
    ON pipeline.search_index_storage_status (datastorage_id) WHERE reindex_requested;
