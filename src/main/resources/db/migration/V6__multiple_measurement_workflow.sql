CREATE TABLE measurement_visibility (
 measurement VARCHAR(64) PRIMARY KEY,
 visible BOOLEAN NOT NULL,
 version BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE release_review (
 id VARCHAR(36) PRIMARY KEY,
 actor VARCHAR(120) NOT NULL,
 expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
 generated BOOLEAN NOT NULL DEFAULT FALSE,
 published BOOLEAN NOT NULL DEFAULT FALSE,
 version BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE release_review_item (
 review_id VARCHAR(36) NOT NULL REFERENCES release_review(id),
 item_order INTEGER NOT NULL,
 measurement VARCHAR(64) NOT NULL,
 dataset_version VARCHAR(255) NOT NULL,
 definition VARCHAR(4000) NOT NULL,
 fingerprint VARCHAR(64) NOT NULL,
 release_id BIGINT,
 PRIMARY KEY(review_id,item_order)
);
