ALTER TABLE public.seat ADD COLUMN free_state_confirmed boolean NOT NULL DEFAULT false;

-- Preserve previously established free states where the database retains occupancy evidence.
UPDATE public.seat AS s
SET free_state_confirmed = true
WHERE s.unoccupied IS TRUE AND (
    EXISTS (SELECT 1 FROM public.history AS h WHERE h.seat_id = s.id AND h.endedat IS NOT NULL)
    OR EXISTS (SELECT 1 FROM public.incomplete_occupancy AS i WHERE i.seat_id = s.id)
);
