-- Backup: persona del equipo que reemplaza a quien se ausenta durante el período (opcional, distinta de la ausente).
ALTER TABLE capacity_absence ADD COLUMN IF NOT EXISTS backup_member_id bigint REFERENCES team_members(id) ON DELETE SET NULL CHECK(backup_member_id IS NULL OR backup_member_id <> member_id);
