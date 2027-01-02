-- deleted_at: when the person deleted the account. data_erased_at: when everything else of theirs was erased, 30 days later.
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP(6);
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS data_erased_at TIMESTAMP(6);
UPDATE public.users u
   SET deleted_at = COALESCE((SELECT MAX(a.created_at) FROM public.admin_actions a
                               WHERE a.action = 'DELETE_ACCOUNT' AND a.target_type = 'USER' AND a.target_id = u.id),
                             now() AT TIME ZONE 'Asia/Manila')
 WHERE u.deleted_at IS NULL AND u.email LIKE 'deleted-%@deleted.invalid';
