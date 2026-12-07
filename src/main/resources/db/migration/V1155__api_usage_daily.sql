-- Fork (2026-12-07): per-day counts of calls to outside services (TMDB, MDBList), flushed about once a minute.
CREATE TABLE api_usage_daily (
    day    DATE        NOT NULL,
    source VARCHAR(20) NOT NULL,
    metric VARCHAR(30) NOT NULL,
    count  BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (day, source, metric)
);
