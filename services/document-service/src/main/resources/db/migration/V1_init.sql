CREATE TABLE documents (
                           id           UUID PRIMARY KEY,
                           filename     VARCHAR(512)  NOT NULL,
                           s3_key       VARCHAR(1024) NOT NULL,
                           content_type VARCHAR(128)  NOT NULL,
                           size_bytes   BIGINT        NOT NULL,
                           uploaded_at  TIMESTAMPTZ   NOT NULL,
                           uploaded_by  VARCHAR(128)
);
CREATE INDEX idx_documents_uploaded_at ON documents (uploaded_at DESC);