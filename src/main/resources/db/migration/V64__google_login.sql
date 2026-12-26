-- Google login. Everyone already here has a password they chose. Idempotent: safe to run twice.
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS google_sub VARCHAR(255);
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS has_password BOOLEAN NOT NULL DEFAULT TRUE;
CREATE UNIQUE INDEX IF NOT EXISTS uk_users_google_sub ON public.users (google_sub);
