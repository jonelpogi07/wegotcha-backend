-- Stores, services and stays a person saved. Idempotent: safe to run twice.
CREATE TABLE IF NOT EXISTS public.favorites (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES public.users(id),
    kind VARCHAR(20) NOT NULL,
    business_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_favorites UNIQUE (user_id, kind, business_id)
);
