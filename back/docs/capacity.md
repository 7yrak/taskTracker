# Capacidad en TaskTracker

Capacidad es un módulo de la instancia local de un propietario. No habilita rutas de clientes KOVA ni copia datos de un entorno a otro.

- **Proyecto:** registra el esfuerzo total y fecha de inicio; consulta las personas asignadas a una semana, su porcentaje y horas efectivas por fecha, y estima el término. El último día usa solo las horas necesarias y las reparte en proporción a la capacidad de ese día. El cálculo no interpreta asignaciones anteriores como horas efectivamente trabajadas.
- **Personas:** el planificador no lista a todo el equipo; se agregan una a una con «Agregar persona» (`capacity_roster`, migración V3) y se sacan con «Quitar», lo que se bloquea mientras tengan asignaciones vigentes. Quien ya tiene asignaciones aparece aunque no se haya agregado.
- **Vista Proyecto:** estado de las horas (alcanzan, faltan o sobran), horas acumuladas por semana, equipo con sus períodos, horas por mes y asignación directa. Las horas consumidas y planificadas se calculan aunque el proyecto no tenga horas totales (`GET /api/capacity/project/{id}/detail`).
- **Descargas:** todas las vistas se descargan en Excel y PDF. El Excel del calendario cubre el año; el PDF, el mes que se está viendo y los dos siguientes.
- **Equipo por día:** grilla tipo Excel (personas en filas, días en columnas, color por proyecto). Se arrastra sobre los días de una persona para asignarla a un proyecto con un porcentaje de su jornada en un período (`capacity_range`). Asignar de nuevo el mismo proyecto en parte del período lo divide; 0% lo quita. Si dos proyectos suman más de 100% en algún día, se rechaza. Los rangos son la base; las reglas semanales y las excepciones por día (API anterior) los sobrescriben por proyecto.
- **Pasado y edición:** la grilla carga 52 semanas alrededor de la fecha elegida y se desliza hacia ambos lados. En el panel de una persona, «Editar» reemplaza una asignación completa (proyecto, período y porcentaje). Al hacer clic en un día (o arrastrar sobre varios) se pueden quitar solo esos días de un proyecto o de una ausencia: el período se parte y conserva el resto. Se guarda por rangos, no día a día; al asignar, los períodos seguidos del mismo proyecto y porcentaje se unen (un fin de semana entre medio no los separa).
- **Vacaciones y ausencias:** pestaña propia para registrar y revisar vacaciones, licencias, días administrativos, permisos y otras (día completo, medio día o algunas horas). También desde la grilla, arrastrando los días o con «+ Ausencia». Se ven con letra y color en cada celda; Disponibilidad indica quién está ausente hoy, cuándo vuelve y sus próximas ausencias; Mensual, Anual y sus Excel suman los días por tipo.
- **Disponibilidad:** por persona, hasta cuándo está asignada, desde cuándo queda libre (próximos 12 meses; fines de semana, feriados y ausencias no cortan una asignación), sus tramos, horas libres de los próximos 30 días y avance de horas de cada proyecto con horas totales: consumidas (asignado hasta ayer, incluso antes de la fecha de inicio), planificadas (de hoy en adelante), sin asignar, exceso y término estimado.
- **Diaria (anterior):** fechas civiles de Chile, calendario continuo de enero a diciembre y edición por persona. Las excepciones diarias prevalecen sobre el porcentaje semanal. Copiar semana anterior conserva las excepciones de destino y no importa las puntuales de origen. Los planes semanales existentes y los conflictos que excedan 100% se omiten.
- **Mensual / Ver año:** horas disponibles, asignadas, libres y sobrecarga. Las horas libres en un día no compensan automáticamente sobrecargas de otro.
- **Excel:** las cuatro vistas exportan XLSX. La hoja diaria tiene una columna de Excel con fecha nativa por día del año, más el nombre de la persona; el detalle incluye proyecto, porcentaje y horas. Los años bisiestos incluyen el 29 de febrero.

## Configuración (mantenedores)

La pantalla **Configuración** (`/settings`, API `/api/catalogs`, migración `V4__configuracion.sql`) edita los estados y selectores del sistema. No existe en las instancias KOVA, que usan los valores de fábrica.

| Lista | Qué se puede hacer |
|---|---|
| Tipos de ausencia, roles del equipo | Agregar, renombrar, ordenar, ocultar y borrar (si no están en uso) |
| Estados de proyecto, tarea y recordatorio; prioridades; ambientes; tipos de evidencia | Renombrar, ordenar y ocultar (si no están en uso y el sistema no depende del valor) |
| Estados de incidente | Renombrar y ordenar |

Los valores con lógica asociada no se agregan: un estado nuevo necesita definir qué hace. También se administran ahí la jornada base, los feriados excepcionales y las horas por proyecto. Los Excel de tareas e incidentes generados en el servidor siguen usando los nombres originales.

## Calendario y disponibilidad

La jornada base parte en **42 h semanales** (8 h 24 min de lunes a viernes), se cambia en Configuración y es editable **por persona y día de la semana**. No es una configuración legal ni laboral del usuario. Se restan vacaciones, licencias médicas, días administrativos y permisos/salidas. La planilla muestra disponibilidad, no diagnósticos. Los tramos coincidentes se unen para no descontarlos dos veces.

Los feriados de Chile se **calculan solos** para cualquier año desde 2023 (`ChileHolidays`): fijos, Semana Santa, Pueblos Indígenas (solsticio), traslados a lunes, Iglesias Evangélicas, interferiados de enero y septiembre, y los regionales de Arica y Magallanes según la región laboral de la persona. Los que se decretan caso a caso (elecciones u otros) se agregan en **Jornada → Agregar feriado complementario**.

## Validación y despliegue

Antes de integrar a la rama que despliega, compila y ejecuta pruebas sobre la revisión exacta, con PostgreSQL desechable en el ensayo de aceptación. `Jenkinsfile.capacity-check` es solo de validación y empaquetado. Ejecuta `mvn -B verify` en `back/` y `npm ci && node --test tests/*.test.cjs && npm run build -- --base-href=/tasktracker/` en `front/`.

El esquema vive en la migraciones Flyway `src/main/resources/db/migration/V2__capacidad.sql`, `V3__capacidad_personas.sql` y `V4__configuracion.sql` (todo es aditivo e idempotente; sirve para bases que ya tenían Capacidad aplicada a mano y para las que no). Al arrancar, la aplicación toma la base existente como línea base V1 y aplica las siguientes. Requiere que el usuario de la aplicación pueda crear tablas en `public` y referenciar `projects` y `team_members`; si no puede, arranca con `TASKTRACKER_FLYWAY=false` y aplica ese mismo archivo con un rol autorizado. Las instancias KOVA (perfil `kova`) no ejecutan migraciones. Conserva una copia verificada del esquema y los datos, así como el JAR y frontend anteriores.

Después de desplegar, prueba ingreso, carga de Equipo y Proyectos existentes, navegación a Capacidad, edición de una semana y exportación. La reversión de aplicación restaura el JAR y frontend previos sin borrar las tablas aditivas si se usaron. No borres las tablas para revertir una regresión de aplicación.
