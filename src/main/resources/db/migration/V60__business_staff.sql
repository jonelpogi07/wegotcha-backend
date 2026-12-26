-- People who help run someone else's store, service or property. Idempotent: safe to run twice.
CREATE TABLE IF NOT EXISTS public.business_staff (
    id BIGSERIAL PRIMARY KEY,
    kind VARCHAR(20) NOT NULL,
    business_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL REFERENCES public.users(id),
    active BOOLEAN NOT NULL DEFAULT FALSE,
    can_confirm_payments BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_business_staff UNIQUE (kind, business_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_business_staff_user ON public.business_staff (user_id);

-- Who did what, for the owner. Kept after someone leaves.
CREATE TABLE IF NOT EXISTS public.staff_actions (
    id BIGSERIAL PRIMARY KEY,
    kind VARCHAR(20) NOT NULL,
    business_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL REFERENCES public.users(id),
    action VARCHAR(200) NOT NULL,
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_staff_actions_business ON public.staff_actions (kind, business_id, id);

-- A staff reply goes out under the owner's name; this keeps who really typed it.
ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS sent_by_id BIGINT;
