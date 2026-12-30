-- Rider waits at the door, brings the order back, or hands it to another rider; the store's reason stays in decline_reason.
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS wait_started_at TIMESTAMP;
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS wait_seen_at TIMESTAMP;
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS return_started_at TIMESTAMP;
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS returned_at TIMESTAMP;
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS resume_status VARCHAR(30);
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS missed_payments INTEGER;
-- The worker's fee is a percent the admin sets. gigster_fee keeps what was agreed when the worker was hired.
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS gigster_fee_percent INTEGER DEFAULT 10;
UPDATE public.system_settings SET gigster_fee_percent = 10 WHERE gigster_fee_percent IS NULL;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS gigster_fee INTEGER;
-- The client says the work is not finished: the three days before it closes by itself start again.
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS not_finished_at TIMESTAMP;
-- No new work until then: two confirmed no-shows in six months.
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS paused_until TIMESTAMP;
-- The guest says they were there after the host marked them a no-show. Safe to run twice.
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS no_show_disputed_at TIMESTAMP;
