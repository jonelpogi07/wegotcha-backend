-- A row is reserved before the upload, so the daily limits hold and a crash leaves something to clean up.
CREATE TABLE IF NOT EXISTS public.chat_photos (
    id BIGSERIAL PRIMARY KEY,
    message_id BIGINT,
    thread_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    client_key VARCHAR(64) NOT NULL,
    public_id VARCHAR(255) NOT NULL,
    url VARCHAR(500),
    created_at TIMESTAMP(6) NOT NULL,
    deleted_at TIMESTAMP(6),
    CONSTRAINT uk_chat_photos_user_key UNIQUE (user_id, client_key),
    CONSTRAINT uk_chat_photos_public_id UNIQUE (public_id)
);
CREATE INDEX IF NOT EXISTS idx_chat_photos_created ON public.chat_photos (created_at);
CREATE INDEX IF NOT EXISTS idx_chat_photos_thread ON public.chat_photos (thread_id);
-- The photos among the messages a report keeps.
ALTER TABLE public.reports ADD COLUMN IF NOT EXISTS chat_photos text[];
