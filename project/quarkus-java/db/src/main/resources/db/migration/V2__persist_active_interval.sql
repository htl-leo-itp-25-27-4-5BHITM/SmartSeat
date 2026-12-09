ALTER TABLE public.seat ADD COLUMN lastacceptedoccupancy timestamp(6) with time zone;

-- Supply the required row only when it is missing, while preserving the operator's value.
INSERT INTO public.duration (id, seconds) VALUES (1, 35)
ON CONFLICT (id) DO NOTHING;

DO $$
BEGIN
    IF EXISTS (SELECT FROM public.duration_id_seq WHERE last_value = 1 AND NOT is_called) THEN
        ALTER TABLE public.duration ALTER COLUMN id RESTART WITH 2;
    END IF;
END
$$;
