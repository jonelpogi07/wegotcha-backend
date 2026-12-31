-- The rider's photo of the items at the store. Safe to run twice.
ALTER TABLE public.merchant_orders ADD COLUMN IF NOT EXISTS pickup_photo_url VARCHAR(1000);
