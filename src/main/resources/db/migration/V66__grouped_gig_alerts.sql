-- One nearby alert can stand for several gigs. Idempotent: safe to run twice.
ALTER TABLE public.notifications ADD COLUMN IF NOT EXISTS group_count INTEGER;
