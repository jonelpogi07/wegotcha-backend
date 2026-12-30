-- When this person last used wegotcha, Manila time. Empty until they open it again. Safe to run twice.
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS last_seen_at TIMESTAMP;
