-- One code per meeting (gig, pickup, delivery, stay): one side shows it, the other enters it to prove both were there.
CREATE TABLE IF NOT EXISTS public.arrival_codes (
    id BIGSERIAL PRIMARY KEY,
    kind VARCHAR(10) NOT NULL,
    ref_id BIGINT NOT NULL,
    pin VARCHAR(4) NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    locked_until TIMESTAMP,
    CONSTRAINT uq_arrival_codes_kind_ref UNIQUE (kind, ref_id)
);

ALTER TABLE IF EXISTS public.job_posts ADD COLUMN IF NOT EXISTS arrived_at TIMESTAMP;
