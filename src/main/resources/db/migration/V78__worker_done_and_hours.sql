-- The worker said the work is done (the client has 24 hours to object), and the hours of an hourly gig. Safe to run twice.
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS worker_done_at TIMESTAMP(6);
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS hours_worked DOUBLE PRECISION;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS gigster_fee_percent INTEGER;
