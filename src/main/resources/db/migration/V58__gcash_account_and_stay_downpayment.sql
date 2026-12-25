-- One GCash account per person, used wherever someone pays them. Idempotent: safe to run twice.
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS gcash_account_name VARCHAR(100);
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS gcash_number VARCHAR(20);
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS gcash_qr_url VARCHAR(1000);

-- Bring over what stores and riders already saved; the store's wins because clients pay it.
UPDATE public.users u SET gcash_account_name = m.gcash_account_name, gcash_number = m.gcash_mobile_number, gcash_qr_url = m.gcash_qr_url
FROM public.merchants m
WHERE m.owner_id = u.id AND u.gcash_number IS NULL
  AND COALESCE(m.gcash_mobile_number, '') <> '' AND COALESCE(m.gcash_qr_url, '') <> '' AND COALESCE(m.gcash_account_name, '') <> '';
UPDATE public.users u SET gcash_account_name = r.gcash_account_name, gcash_number = r.gcash_number, gcash_qr_url = r.gcash_qr_url
FROM public.partner_riders r
WHERE r.user_id = u.id AND u.gcash_number IS NULL
  AND COALESCE(r.gcash_number, '') <> '' AND COALESCE(r.gcash_qr_url, '') <> '' AND COALESCE(r.gcash_account_name, '') <> '';

-- The old columns stay for a rollback, but new riders no longer fill them.
ALTER TABLE public.partner_riders ALTER COLUMN gcash_account_name DROP NOT NULL;
ALTER TABLE public.partner_riders ALTER COLUMN gcash_number DROP NOT NULL;
ALTER TABLE public.partner_riders ALTER COLUMN gcash_qr_url DROP NOT NULL;

-- A host may ask for part of the stay up front, paid straight to their GCash.
ALTER TABLE public.properties ADD COLUMN IF NOT EXISTS downpayment_percent INTEGER NOT NULL DEFAULT 0;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS downpayment_percent INTEGER NOT NULL DEFAULT 0;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS downpayment_amount DOUBLE PRECISION NOT NULL DEFAULT 0;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS downpayment_round INTEGER NOT NULL DEFAULT 0;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS downpayment_refund DOUBLE PRECISION;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS payment_deadline TIMESTAMP;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS payment_submitted_at TIMESTAMP;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS payment_confirmed_at TIMESTAMP;
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS payment_reference VARCHAR(100);
ALTER TABLE public.stay_bookings ADD COLUMN IF NOT EXISTS payment_proof_url VARCHAR(1000);
