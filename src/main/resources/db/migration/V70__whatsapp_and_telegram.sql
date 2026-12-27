-- WhatsApp and Telegram next to Viber and Messenger. Idempotent: safe to run twice.
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS whatsapp_number VARCHAR(255);
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS telegram VARCHAR(255);
