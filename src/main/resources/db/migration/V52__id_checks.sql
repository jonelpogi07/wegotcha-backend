-- One row per ID a person sends before they can earn. The number and birth date are cleared once an admin decides;
-- only keyed codes stay, to spot the same person on a second account.
CREATE TABLE IF NOT EXISTS public.id_checks (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES public.users(id),
    status VARCHAR(10) NOT NULL,
    id_type VARCHAR(20) NOT NULL,
    id_number VARCHAR(40),
    birth_date DATE,
    id_photo VARCHAR(255),
    selfie_photo VARCHAR(255),
    id_code VARCHAR(64),
    person_code VARCHAR(64),
    reason VARCHAR(300),
    bonus_given BOOLEAN NOT NULL DEFAULT FALSE,
    reviewed_by BIGINT,
    reviewed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    account_deleted_at TIMESTAMP
);

-- A deleted account frees its ID, and a rejected or waiting one never blocks the real owner.
CREATE UNIQUE INDEX IF NOT EXISTS uq_id_checks_live_id ON public.id_checks (id_code)
    WHERE status = 'APPROVED' AND account_deleted_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_id_checks_one_pending ON public.id_checks (user_id) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS idx_id_checks_person ON public.id_checks (person_code);
CREATE INDEX IF NOT EXISTS idx_id_checks_status ON public.id_checks (status, created_at);

ALTER TABLE IF EXISTS public.users ADD COLUMN IF NOT EXISTS id_verified_at TIMESTAMP;
-- Riders now use the shared ID check.
ALTER TABLE IF EXISTS public.partner_riders ALTER COLUMN valid_id_url DROP NOT NULL;
