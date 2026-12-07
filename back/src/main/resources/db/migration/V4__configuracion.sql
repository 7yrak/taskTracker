-- Mantenedores: opciones de los selectores y jornada base. Idempotente.
CREATE TABLE IF NOT EXISTS catalog_option (
  catalog varchar(32) NOT NULL,
  code varchar(60) NOT NULL,
  label varchar(80) NOT NULL,
  color varchar(7),
  letter varchar(2),
  sort_order integer NOT NULL,
  active boolean NOT NULL DEFAULT TRUE,
  PRIMARY KEY (catalog, code)
);

CREATE TABLE IF NOT EXISTS capacity_default_week (
  id integer PRIMARY KEY CHECK (id = 1),
  mon integer NOT NULL, tue integer NOT NULL, wed integer NOT NULL, thu integer NOT NULL,
  fri integer NOT NULL, sat integer NOT NULL, sun integer NOT NULL
);

INSERT INTO catalog_option (catalog, code, label, color, letter, sort_order)
SELECT v.catalog, v.code, v.label, v.color, v.letter, v.sort_order
FROM (VALUES
  ('PROJECT_STATUS','INITIATED','Iniciado','#64748B','',1),
  ('PROJECT_STATUS','PLANNING','Planificación','#2563EB','',2),
  ('PROJECT_STATUS','IN_PROGRESS','En Ejecución','#0E7490','',3),
  ('PROJECT_STATUS','ON_HOLD','Detenido','#DC2626','',4),
  ('PROJECT_STATUS','MONITORING','Seguimiento y Control','#7C3AED','',5),
  ('PROJECT_STATUS','COMPLETED','Finalizado','#047857','',6),
  ('PROJECT_STATUS','CLOSED','Cerrado','#1E293B','',7),
  ('TASK_STATUS','TODO','Pendiente','','',1),
  ('TASK_STATUS','IN_PROGRESS','En progreso','','',2),
  ('TASK_STATUS','IN_REVIEW','En revisión','','',3),
  ('TASK_STATUS','DONE','Completada','','',4),
  ('TASK_STATUS','BLOCKED','Bloqueada','','',5),
  ('TASK_STATUS','STOPPED','Detenido','','',6),
  ('PRIORITY','LOW','Baja','','',1),
  ('PRIORITY','MEDIUM','Media','','',2),
  ('PRIORITY','HIGH','Alta','','',3),
  ('PRIORITY','CRITICAL','Crítica','','',4),
  ('INCIDENT_STATUS','REGISTERED','Registrado','','',1),
  ('INCIDENT_STATUS','DEVELOPMENT','En desarrollo · DESA','','',2),
  ('INCIDENT_STATUS','CERT','En certificación · CERT','','',3),
  ('INCIDENT_STATUS','QA_APPROVED','Certificado por QA','','',4),
  ('INCIDENT_STATUS','UAT','Validación del cliente · UAT','','',5),
  ('INCIDENT_STATUS','CLIENT_APPROVED','Aprobado · pendiente PROD','','',6),
  ('INCIDENT_STATUS','CLOSED','Desplegado · cerrado','','',7),
  ('INCIDENT_STATUS','CANCELLED','Cancelado','','',8),
  ('ENVIRONMENT','DESA','DESA','','',1),
  ('ENVIRONMENT','CERT','CERT','','',2),
  ('ENVIRONMENT','UAT','UAT','','',3),
  ('ENVIRONMENT','PROD','PROD','','',4),
  ('REMINDER_STATUS','PENDING','Pendiente','','',1),
  ('REMINDER_STATUS','IN_PROGRESS','En Progreso','','',2),
  ('REMINDER_STATUS','COMPLETED','Completado','','',3),
  ('REMINDER_STATUS','OVERDUE','Vencido','','',4),
  ('EVIDENCE_TYPE','INCIDENT','Del incidente','','',1),
  ('EVIDENCE_TYPE','CORRECTION','De la corrección','','',2),
  ('ABSENCE_TYPE','VACACIONES','Vacaciones','#FACC15','V',1),
  ('ABSENCE_TYPE','LICENCIA','Licencia médica','#F87171','L',2),
  ('ABSENCE_TYPE','ADMINISTRATIVO','Día administrativo','#2DD4BF','A',3),
  ('ABSENCE_TYPE','PERMISO','Permiso o salida','#F9A8D4','P',4),
  ('ABSENCE_TYPE','OTRA','Otra ausencia','#94A3B8','O',5)
) AS v(catalog, code, label, color, letter, sort_order)
WHERE NOT EXISTS (SELECT 1 FROM catalog_option o WHERE o.catalog = v.catalog AND o.code = v.code);

-- Los roles que ya usa el equipo quedan como opciones.
INSERT INTO catalog_option (catalog, code, label, color, letter, sort_order)
SELECT 'ROLE', r.name, r.name, '', '', 1
FROM (SELECT DISTINCT SUBSTRING(TRIM(role), 1, 60) AS name FROM team_members WHERE role IS NOT NULL AND TRIM(role) <> '') r
WHERE NOT EXISTS (SELECT 1 FROM catalog_option o WHERE o.catalog = 'ROLE' AND o.code = r.name);
