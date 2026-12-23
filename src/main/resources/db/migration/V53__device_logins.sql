-- One row per phone with fingerprint login turned on. Only a hash of the phone's key is kept.
CREATE TABLE IF NOT EXISTS public.device_logins (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES public.users(id),
    key_hash VARCHAR(64) NOT NULL UNIQUE,
    token_version INTEGER NOT NULL,
    last_used_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_device_logins_user ON public.device_logins (user_id);
