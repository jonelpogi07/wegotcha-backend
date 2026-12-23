-- One row per code emailed before sign-up. Rows are deleted after a day.
CREATE TABLE IF NOT EXISTS public.email_codes (
    id BIGSERIAL PRIMARY KEY,
    email VARCHAR(255) NOT NULL,
    code VARCHAR(6),
    tries INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_email_codes_email ON public.email_codes (email, id);
