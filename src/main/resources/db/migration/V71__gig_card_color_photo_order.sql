-- Gig card color and design, and a saved order for gig photos (the first one is the cover). Safe to run twice.
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS card_color VARCHAR(20);
ALTER TABLE public.job_posts ADD COLUMN IF NOT EXISTS card_design VARCHAR(20);
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema = 'public' AND table_name = 'job_post_images' AND column_name = 'image_order') THEN
        ALTER TABLE public.job_post_images ADD COLUMN image_order INTEGER NOT NULL DEFAULT 0;
        UPDATE public.job_post_images i SET image_order = o.n
        FROM (SELECT ctid AS row_id, row_number() OVER (PARTITION BY job_post_id ORDER BY ctid) - 1 AS n
              FROM public.job_post_images) o
        WHERE i.ctid = o.row_id;
    END IF;
END $$;
