-- Gigs without a date ask "still need help?" and close when nobody answers. Idempotent: safe to run twice.
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS still_open_at TIMESTAMP;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS still_open_asked_at TIMESTAMP;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS no_applicants_at TIMESTAMP;
