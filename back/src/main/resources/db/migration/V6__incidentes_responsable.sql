-- Responsable de un incidente enlazado a una persona de Equipo. Sin enlace, queda el texto de la planilla.
ALTER TABLE prod_incident ADD COLUMN IF NOT EXISTS assignee_id bigint REFERENCES team_members(id) ON DELETE SET NULL;
