-- The rider's photo of the closed store, shown to the admin who settles the report. Safe to run twice.
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS not_there_photo_url VARCHAR(1000);
