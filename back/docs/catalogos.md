# Listas de Configuración

Todas las listas admiten valores nuevos. Los de fábrica conservan su lógica (se renombran u ocultan, no se borran).

- Estado de proyecto propio: el proyecto se considera activo y las tareas no lo cambian.
- Estado de tarea propio: la tarea se considera abierta (no terminada).

## Si Configuración dice que la base todavía limita una lista

Al arrancar, la aplicación intenta quitar las restricciones antiguas, pero no puede en tablas cuyo dueño es otro
usuario. Ejecuta esto una vez como dueño de las tablas (por ejemplo, `postgres`):

```sql
ALTER TABLE projects DROP CONSTRAINT IF EXISTS projects_status_check;
ALTER TABLE tasks DROP CONSTRAINT IF EXISTS tasks_status_check;
ALTER TABLE tasks DROP CONSTRAINT IF EXISTS tasks_priority_check;
ALTER TABLE reminders DROP CONSTRAINT IF EXISTS reminders_status_check;
```
