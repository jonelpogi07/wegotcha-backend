-- Admin switch: stores take orders only while a rider is near. Off until there are riders. Idempotent: safe to run twice.
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS rider_near_required BOOLEAN NOT NULL DEFAULT FALSE;
