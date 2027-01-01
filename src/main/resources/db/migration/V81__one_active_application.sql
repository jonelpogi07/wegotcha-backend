-- Two taps at the same moment could save two applications. The database now refuses the second one.
CREATE UNIQUE INDEX IF NOT EXISTS uq_applications_active ON public.applications (job_id, applicant_id)
    WHERE status IN ('PENDING', 'INVITED', 'SCREENING', 'OFFERED', 'ACCEPTED');
CREATE UNIQUE INDEX IF NOT EXISTS uq_applications_hired ON public.applications (job_id) WHERE status = 'ACCEPTED';
