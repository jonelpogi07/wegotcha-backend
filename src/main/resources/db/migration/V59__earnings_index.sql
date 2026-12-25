-- The Earnings page reads a host's stays by property.
CREATE INDEX IF NOT EXISTS idx_stay_property ON public.stay_bookings (property_id);
