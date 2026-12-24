-- When a gig finished or was cancelled. Older rows stay empty on purpose: their real time was never saved.
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS completed_at TIMESTAMP;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMP;
-- Admin numbers leave out work before this date, so tests never reach a report.
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS count_from DATE;
