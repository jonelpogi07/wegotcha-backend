-- Problems the app or website hit on someone's phone, grouped so one bug is one row. Holds no account. Safe to run twice.
CREATE TABLE IF NOT EXISTS public.crash_reports (
    id BIGSERIAL PRIMARY KEY,
    fingerprint VARCHAR(64) NOT NULL,
    source VARCHAR(10) NOT NULL,
    version VARCHAR(60),
    place VARCHAR(200),
    message VARCHAR(500) NOT NULL,
    stack VARCHAR(4000),
    seen_count INTEGER NOT NULL DEFAULT 1,
    first_seen_at TIMESTAMP NOT NULL,
    last_seen_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_crash_reports_fingerprint UNIQUE (fingerprint)
);
