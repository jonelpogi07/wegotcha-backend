-- The person behind a notification, so the list can show their photo. Safe to run twice.
ALTER TABLE public.notifications ADD COLUMN IF NOT EXISTS actor_id BIGINT REFERENCES public.users(id) ON DELETE SET NULL;
