-- 0 means no limit.
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS review_photos_per_day INTEGER NOT NULL DEFAULT 0;
