-- 0 means no limit.
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS max_active_gigs INTEGER NOT NULL DEFAULT 0;
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS gig_photos_per_day INTEGER NOT NULL DEFAULT 0;
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS profile_photos_per_day INTEGER NOT NULL DEFAULT 0;
-- Who uploaded each gig and profile photo: counted for the daily limits, and the only photos that may be deleted.
CREATE TABLE IF NOT EXISTS public.photo_uploads (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    kind VARCHAR(10) NOT NULL,
    public_id VARCHAR(255) NOT NULL,
    url VARCHAR(500),
    created_at TIMESTAMP(6) NOT NULL,
    deleted_at TIMESTAMP(6),
    CONSTRAINT uk_photo_uploads_public_id UNIQUE (public_id)
);
CREATE INDEX IF NOT EXISTS idx_photo_uploads_user ON public.photo_uploads (user_id, kind, created_at);
CREATE INDEX IF NOT EXISTS idx_photo_uploads_url ON public.photo_uploads (url);
