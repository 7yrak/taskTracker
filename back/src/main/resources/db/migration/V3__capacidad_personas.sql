-- Personas que se planifican en Capacidad (se agregan una a una). Idempotente.
CREATE TABLE IF NOT EXISTS capacity_roster (
  member_id bigint PRIMARY KEY REFERENCES team_members(id) ON DELETE CASCADE,
  added_on date NOT NULL DEFAULT CURRENT_DATE
);
