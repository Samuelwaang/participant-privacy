CREATE TABLE source_selection (
 measurement VARCHAR(64) PRIMARY KEY,
 snapshot_id VARCHAR(64) NOT NULL,
 selected_by VARCHAR(120) NOT NULL,
 selected_at TIMESTAMP WITH TIME ZONE NOT NULL,
 version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX privacy_release_published ON privacy_release(published_at DESC, summary_id DESC);
