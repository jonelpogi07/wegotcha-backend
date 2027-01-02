-- Requests a client may have waiting for an answer at the same time; 0 means no limit.
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS max_waiting_orders INTEGER NOT NULL DEFAULT 3;
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS max_waiting_stays INTEGER NOT NULL DEFAULT 3;
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS max_waiting_bookings INTEGER NOT NULL DEFAULT 5;

-- The payment the store refused the first time, kept for the admin.
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS first_reference_number VARCHAR(100);
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS first_proof_url VARCHAR(1000);

-- Closed by its owner, unlike is_active = false by an admin. Only the owner's own closing can be opened again.
ALTER TABLE public.merchants ADD COLUMN IF NOT EXISTS closed_at TIMESTAMP(6);
ALTER TABLE public.service_providers ADD COLUMN IF NOT EXISTS closed_at TIMESTAMP(6);

-- flagged_at: an admin must look at it. Same meaning as on merchant_orders.
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS flagged_at TIMESTAMP(6);
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS flag_reason VARCHAR(40);
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS check_in_asks INTEGER NOT NULL DEFAULT 0;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS check_in_asked_at TIMESTAMP(6);
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS said_no_guest_at TIMESTAMP(6);

ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS flagged_at TIMESTAMP(6);
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS flag_reason VARCHAR(40);
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS first_done_at TIMESTAMP(6);
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS not_finished_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS happened_asks INTEGER NOT NULL DEFAULT 0;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS happened_asked_at TIMESTAMP(6);
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS worker_says_happened BOOLEAN;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS client_says_happened BOOLEAN;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS said_happened_at TIMESTAMP(6);
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS code_unused_at TIMESTAMP(6);

CREATE INDEX IF NOT EXISTS idx_stay_bookings_flagged ON public.stay_bookings (flagged_at) WHERE flagged_at IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_job_posts_flagged ON public.job_posts (flagged_at) WHERE flagged_at IS NOT NULL;

-- The part of a system fee the balance could not cover. Taken first when new GigCoins come in.
CREATE TABLE IF NOT EXISTS public.owed_fees (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    amount INTEGER NOT NULL,
    type VARCHAR(40) NOT NULL,
    description VARCHAR(400) NOT NULL,
    job_id BIGINT,
    created_at TIMESTAMP(6) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_owed_fees_user ON public.owed_fees (user_id);

-- Orders a rider handed back: they cannot take the same one again.
CREATE TABLE IF NOT EXISTS public.rider_drops (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    counts BOOLEAN NOT NULL,
    dropped_at TIMESTAMP(6) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_rider_drops_user ON public.rider_drops (user_id, dropped_at);
CREATE INDEX IF NOT EXISTS idx_rider_drops_order ON public.rider_drops (order_id);

-- Work already called done before this rule: the client can no longer cancel it either.
UPDATE public.job_posts SET first_done_at = worker_done_at WHERE worker_done_at IS NOT NULL;
