-- The live rule was made before user and listing reports existed, so saving one failed.
ALTER TABLE public.reports DROP CONSTRAINT IF EXISTS reports_type_check;
ALTER TABLE public.reports ADD CONSTRAINT reports_type_check
    CHECK (type IN ('GIG_REPORT', 'CHAT_REPORT', 'USER_REPORT', 'LISTING_REPORT'));
-- Notes may be 300 characters long.
ALTER TABLE public.reports ALTER COLUMN note TYPE VARCHAR(500);
