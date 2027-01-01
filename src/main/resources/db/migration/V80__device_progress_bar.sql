-- True for phones whose app can draw the delivery progress bar. Safe to run twice.
ALTER TABLE public.device_push_tokens ADD COLUMN IF NOT EXISTS progress BOOLEAN NOT NULL DEFAULT FALSE;
