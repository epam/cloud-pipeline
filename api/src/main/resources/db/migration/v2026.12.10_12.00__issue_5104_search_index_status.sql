-- The search services (elasticsearch-agent) write these tables, the API reads them.

CREATE TABLE IF NOT EXISTS pipeline.search_index_service (
    service_name TEXT NOT NULL,
    pod_name TEXT NOT NULL,
    version TEXT,
    synchronizers TEXT[] NOT NULL DEFAULT '{}',
    scheduler_delay BIGINT,
    started TIMESTAMP WITH TIME ZONE,
    heartbeat TIMESTAMP WITH TIME ZONE,
    cycle_started TIMESTAMP WITH TIME ZONE,
    cycle_finished TIMESTAMP WITH TIME ZONE,
    activity TEXT,
    PRIMARY KEY (service_name, pod_name)
);

CREATE TABLE IF NOT EXISTS pipeline.search_index_type_status (
    sync_type TEXT NOT NULL PRIMARY KEY,
    status TEXT,
    service_name TEXT,
    last_started TIMESTAMP WITH TIME ZONE,
    last_finished TIMESTAMP WITH TIME ZONE,
    last_success TIMESTAMP WITH TIME ZONE,
    duration_ms BIGINT,
    documents BIGINT,
    failed BIGINT,
    events_loaded BIGINT,
    last_error TEXT
);

CREATE TABLE IF NOT EXISTS pipeline.search_index_storage_status (
    datastorage_id BIGINT NOT NULL PRIMARY KEY,
    sync_type TEXT,
    status TEXT,
    service_name TEXT,
    last_started TIMESTAMP WITH TIME ZONE,
    last_finished TIMESTAMP WITH TIME ZONE,
    last_success TIMESTAMP WITH TIME ZONE,
    duration_ms BIGINT,
    documents BIGINT,
    last_error TEXT,
    consecutive_failures INTEGER NOT NULL DEFAULT 0,
    last_update TIMESTAMP WITH TIME ZONE,
    reindex_requested BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT search_index_storage_status_datastorage_id_fk FOREIGN KEY (datastorage_id)
        REFERENCES pipeline.datastorage(datastorage_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS pipeline.search_index_failed_entity (
    object_type TEXT NOT NULL,
    object_id BIGINT NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    first_failed TIMESTAMP WITH TIME ZONE,
    last_failed TIMESTAMP WITH TIME ZONE,
    dropped BOOLEAN NOT NULL DEFAULT FALSE,
    last_error TEXT,
    service_name TEXT,
    PRIMARY KEY (object_type, object_id)
);
