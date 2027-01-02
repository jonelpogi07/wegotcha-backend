ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS hours_asked_at TIMESTAMP(6);
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS cancelled_by_id BIGINT;
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS not_paid_reported_at TIMESTAMP(6);

-- Saved when the stay is booked, so a later edit of the property does not change what the guest agreed to.
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS check_in_time TIME(6);
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS pin_lat DOUBLE PRECISION;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS pin_lng DOUBLE PRECISION;
-- The downpayment the host refused the first time, kept for the admin.
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS first_payment_reference VARCHAR(100);
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS first_payment_proof_url VARCHAR(1000);
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS downpayment_refused_count INTEGER NOT NULL DEFAULT 0;
-- The host broke an accepted stay. cancelled_by alone is also set when they only decline a request.
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS host_cancelled_at TIMESTAMP(6);

UPDATE public.stay_bookings b SET check_in_time = COALESCE(p.check_in_time, TIME '14:00'), pin_lat = p.lat, pin_lng = p.lng
FROM public.properties p WHERE p.id = b.property_id AND b.check_in_time IS NULL;

-- Gigs that ended while marked stayed in the admin's check list forever.
UPDATE public.job_posts SET flagged_at = NULL WHERE flagged_at IS NOT NULL AND status IN ('COMPLETED', 'CANCELLED');
