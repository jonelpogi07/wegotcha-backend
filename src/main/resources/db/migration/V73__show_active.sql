-- Whether others may see that this person is active now. Safe to run twice.
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS show_active BOOLEAN NOT NULL DEFAULT TRUE;
