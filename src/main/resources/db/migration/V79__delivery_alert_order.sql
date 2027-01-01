-- A "New delivery job" alert opens its own order. Older alerts only had the order in their key. Safe to run twice.
UPDATE public.notifications SET link = '/rider?order=' || split_part(event_key, ':', 3)
WHERE type = 'RIDER_JOB' AND link = '/rider' AND event_key ~ '^rider-job:DELIVERY:[0-9]+:';
