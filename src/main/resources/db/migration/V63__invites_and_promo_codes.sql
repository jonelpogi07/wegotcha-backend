-- Invite a friend and promo codes, both paid in GigCoins. The amounts start at 0, which means off. Idempotent: safe to run twice.
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS invite_inviter_coins INTEGER NOT NULL DEFAULT 0;
ALTER TABLE public.system_settings ADD COLUMN IF NOT EXISTS invite_friend_coins INTEGER NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS public.invites (
    id BIGSERIAL PRIMARY KEY,
    inviter_id BIGINT NOT NULL REFERENCES public.users(id),
    friend_id BIGINT NOT NULL REFERENCES public.users(id),
    inviter_coins INTEGER NOT NULL,
    friend_coins INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL,
    paid_at TIMESTAMP,
    CONSTRAINT uk_invites_friend UNIQUE (friend_id)
);
CREATE INDEX IF NOT EXISTS idx_invites_inviter ON public.invites (inviter_id);

CREATE TABLE IF NOT EXISTS public.promo_codes (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(20) NOT NULL,
    coins INTEGER NOT NULL,
    max_uses INTEGER NOT NULL,
    used INTEGER NOT NULL DEFAULT 0,
    last_day DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_promo_codes_code UNIQUE (code)
);

CREATE TABLE IF NOT EXISTS public.promo_redemptions (
    id BIGSERIAL PRIMARY KEY,
    promo_id BIGINT NOT NULL REFERENCES public.promo_codes(id),
    user_id BIGINT NOT NULL REFERENCES public.users(id),
    coins INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_promo_redemptions UNIQUE (promo_id, user_id)
);

ALTER TABLE public.gig_coin_transactions DROP CONSTRAINT IF EXISTS gig_coin_transactions_type_check;
ALTER TABLE public.gig_coin_transactions ADD CONSTRAINT gig_coin_transactions_type_check
    CHECK (type IN ('SIGNUP_BONUS', 'STANDARD_GIG_POST', 'MERCHANT_GIG_POST', 'SERVICE_GIG_POST', 'GIG_CANCEL_REFUND', 'COMPLETION_DEDUCTION_MERCHANT', 'COMPLETION_DEDUCTION_SERVICE', 'COMPLETION_DEDUCTION_STAY', 'COMPLETION_DEDUCTION_GIGSTER_BOOKING', 'ADMIN_ADJUSTMENT', 'REPORT_REFUND', 'SCREENING_FEE', 'GCASH_TOPUP', 'INVITE_BONUS', 'PROMO_CODE'));
