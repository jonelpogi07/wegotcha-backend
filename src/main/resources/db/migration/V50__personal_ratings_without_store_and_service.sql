-- A person's rating no longer includes ratings of their store or service (ReviewRepository.PERSONAL).
DO $$
BEGIN
    IF to_regclass('public.reviews') IS NOT NULL AND to_regclass('public.users') IS NOT NULL
       AND to_regclass('public.job_posts') IS NOT NULL THEN
        UPDATE public.users u
        SET rating_average = COALESCE(s.average, 0), rating_count = COALESCE(s.total, 0)
        FROM (
            SELECT r.reviewee_id,
                   AVG(r.rating) FILTER (WHERE p.personal) AS average,
                   COUNT(*) FILTER (WHERE p.personal) AS total
            FROM public.reviews r
            CROSS JOIN LATERAL (
                SELECT r.work_type <> 'MERCHANT_STORE' AND NOT (
                    r.work_type IN ('STANDARD', 'DIRECT_BOOKING') AND EXISTS (
                        SELECT 1 FROM public.job_posts j
                        WHERE j.id = r.work_id AND j.poster_id = r.reviewer_id AND j.source_type = 'SERVICE')) AS personal
            ) p
            GROUP BY r.reviewee_id
        ) s
        WHERE s.reviewee_id = u.id;
    END IF;
END
$$;
