-- Dar de baja a una persona sin borrar su historial. Idempotente.
ALTER TABLE team_members ADD COLUMN IF NOT EXISTS active boolean NOT NULL DEFAULT TRUE;
