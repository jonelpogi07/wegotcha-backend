-- Maya is no longer a way to pay. A leftover row would fail to load, so it becomes cash. Idempotent: safe to run twice.
DO $$
DECLARE c RECORD;
BEGIN
    IF to_regclass('public.stay_bookings') IS NOT NULL THEN
        UPDATE public.stay_bookings SET payment_method = 'CASH' WHERE payment_method = 'MAYA';
    END IF;
    IF to_regclass('public.job_post_payment_methods') IS NOT NULL THEN
        DELETE FROM public.job_post_payment_methods m WHERE m.payment_methods = 'MAYA'
            AND EXISTS (SELECT 1 FROM public.job_post_payment_methods o
                        WHERE o.job_post_id = m.job_post_id AND o.payment_methods <> 'MAYA');
        UPDATE public.job_post_payment_methods SET payment_methods = 'CASH' WHERE payment_methods = 'MAYA';
        FOR c IN SELECT conname FROM pg_constraint
                 WHERE conrelid = 'public.job_post_payment_methods'::regclass AND contype = 'c' LOOP
            EXECUTE format('ALTER TABLE public.job_post_payment_methods DROP CONSTRAINT %I', c.conname);
        END LOOP;
        ALTER TABLE public.job_post_payment_methods ADD CONSTRAINT job_post_payment_methods_payment_methods_check
            CHECK (payment_methods IN ('CASH', 'GCASH'));
    END IF;
END $$;
