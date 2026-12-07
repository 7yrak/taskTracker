# Listas de Configuración

Todas las listas admiten valores nuevos. Los de fábrica conservan su lógica (se renombran u ocultan, no se borran).

- Estado de proyecto propio: el proyecto se considera activo y las tareas no lo cambian.
- Estado de tarea propio: la tarea se considera abierta (no terminada).
- Estado de incidente propio: es una pausa fuera del flujo. Se entra desde cualquier etapa abierta y «Retomar» vuelve a la anterior.

## Si Configuración dice que la base todavía limita una lista

Al arrancar, la aplicación intenta quitar las restricciones antiguas, pero no puede en tablas cuyo dueño es otro
usuario. Ejecuta esto una vez como dueño de las tablas (por ejemplo, `postgres`):

```sql
ALTER TABLE projects DROP CONSTRAINT IF EXISTS projects_status_check;
ALTER TABLE tasks DROP CONSTRAINT IF EXISTS tasks_status_check;
ALTER TABLE tasks DROP CONSTRAINT IF EXISTS tasks_priority_check;
ALTER TABLE incidents DROP CONSTRAINT IF EXISTS incidents_priority_check;
ALTER TABLE incidents DROP CONSTRAINT IF EXISTS incidents_status_check;
ALTER TABLE incidents DROP CONSTRAINT IF EXISTS incidents_detected_environment_check;
ALTER TABLE incident_events DROP CONSTRAINT IF EXISTS incident_events_from_status_check;
ALTER TABLE incident_events DROP CONSTRAINT IF EXISTS incident_events_to_status_check;
ALTER TABLE reminders DROP CONSTRAINT IF EXISTS reminders_status_check;
```
