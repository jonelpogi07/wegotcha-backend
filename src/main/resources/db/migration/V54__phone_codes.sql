-- One row per code asked for. An admin texts the code by hand; it is cleared once used, replaced or locked.
CREATE TABLE IF NOT EXISTS public.phone_codes (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES public.users(id),
    code VARCHAR(6),
    tries INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL,
    sent_at TIMESTAMP
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_phone_codes_one_open ON public.phone_codes (user_id) WHERE code IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_phone_codes_user ON public.phone_codes (user_id, created_at);
