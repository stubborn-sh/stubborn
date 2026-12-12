-- Files a contract references relative to itself (bodyFromFile, bodyFromFileAsBytes,
-- fileContentFromFileAsBytes, kafka.avro.schemaFromFile). They are stored next to the
-- contracts of an application version, under a path relative to the contracts root, so a
-- stub downloaded from the broker can resolve them the same way it does on disk.
CREATE TABLE contract_files (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    application_id   UUID NOT NULL REFERENCES applications(id) ON DELETE CASCADE,
    version          VARCHAR(64) NOT NULL,
    path             VARCHAR(512) NOT NULL,
    content          BYTEA NOT NULL,
    content_hash     VARCHAR(64) NOT NULL,
    branch           VARCHAR(128),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_contract_files_app_version_path UNIQUE (application_id, version, path)
);

CREATE INDEX idx_contract_files_app_version ON contract_files (application_id, version);
