# Capacidad en TaskTracker

Capacidad es un módulo de la instancia local de un propietario. No habilita rutas de clientes KOVA ni copia datos de un entorno a otro.

- **Proyecto:** registra el esfuerzo total y fecha de inicio; consulta las personas asignadas a una semana, su porcentaje y horas efectivas por fecha, y estima el término. El último día usa solo las horas necesarias y las reparte en proporción a la capacidad de ese día. El cálculo no interpreta asignaciones anteriores como horas efectivamente trabajadas.
- **Personas:** el planificador no lista a todo el equipo; se agregan una a una con «Agregar persona» (`capacity_roster`, migración V3) y se sacan con «Quitar», lo que se bloquea mientras tengan asignaciones vigentes. Quien ya tiene asignaciones aparece aunque no se haya agregado.
- **Equipo por día:** grilla tipo Excel (personas en filas, días en columnas, color por proyecto). Se arrastra sobre los días de una persona para asignarla a un proyecto con un porcentaje de su jornada en un período (`capacity_range`). Asignar de nuevo el mismo proyecto en parte del período lo divide; 0% lo quita. Si dos proyectos suman más de 100% en algún día, se rechaza. Los rangos son la base; las reglas semanales y las excepciones por día (API anterior) los sobrescriben por proyecto.
- **Disponibilidad:** por persona, hasta cuándo está asignada, desde cuándo queda libre (próximos 12 meses; fines de semana, feriados y ausencias no cortan una asignación), sus tramos, horas libres de los próximos 30 días y avance de horas de cada proyecto con horas totales (consumidas hasta hoy, por consumir y término estimado).
- **Diaria (anterior):** fechas civiles de Chile, calendario continuo de enero a diciembre y edición por persona. Las excepciones diarias prevalecen sobre el porcentaje semanal. Copiar semana anterior conserva las excepciones de destino y no importa las puntuales de origen. Los planes semanales existentes y los conflictos que excedan 100% se omiten.
- **Mensual / Ver año:** horas disponibles, asignadas, libres y sobrecarga. Las horas libres en un día no compensan automáticamente sobrecargas de otro.
- **Excel:** las cuatro vistas exportan XLSX. La hoja diaria tiene una columna de Excel con fecha nativa por día del año, más el nombre de la persona; el detalle incluye proyecto, porcentaje y horas. Los años bisiestos incluyen el 29 de febrero.

## Calendario y disponibilidad

La jornada por defecto es 8 h de lunes a viernes y es editable **por persona y día de la semana**. No es una configuración legal ni laboral del usuario. Se restan vacaciones, licencias médicas, días administrativos y permisos/salidas. La planilla muestra disponibilidad, no diagnósticos. Los tramos coincidentes se unen para no descontarlos dos veces.

El calendario nacional inicial para 2026–2027 usa AIP Chile, Volumen I, GEN 2.1-3 (DGAC, edición 26-11-2026) y [Ley 2977](https://www.bcn.cl/leychile/navegar?idNorma=23639). Incluye los recurrentes regionales verificados de [Arica y Parinacota](https://www.bcn.cl/leychile/navegar?idLey=20663) y Magallanes (Ley 21.704). Agrega feriados nacionales, regionales, locales o extraordinarios desde **Jornada y ausencias → Agregar feriado complementario**. Para otros años se incluye la base de fechas fijas y la interfaz advierte que hay que revisar los días móviles y excepcionales. No hace falta enviar calendarios ni ausencias de personas a un servicio externo.

## Validación y despliegue

Antes de integrar a la rama que despliega, compila y ejecuta pruebas sobre la revisión exacta, con PostgreSQL desechable en el ensayo de aceptación. `Jenkinsfile.capacity-check` es solo de validación y empaquetado. Ejecuta `mvn -B verify` en `back/` y `npm ci && node --test tests/*.test.cjs && npm run build -- --base-href=/tasktracker/` en `front/`.

El esquema vive en la migraciones Flyway `src/main/resources/db/migration/V2__capacidad.sql` y `V3__capacidad_personas.sql` (todo es `CREATE TABLE IF NOT EXISTS`, aditivo e idempotente; sirve para bases que ya tenían Capacidad aplicada a mano y para las que no). Al arrancar, la aplicación toma la base existente como línea base V1 y aplica solo V2. Requiere que el usuario de la aplicación pueda crear tablas en `public` y referenciar `projects` y `team_members`; si no puede, arranca con `TASKTRACKER_FLYWAY=false` y aplica ese mismo archivo con un rol autorizado. Las instancias KOVA (perfil `kova`) no ejecutan migraciones. Conserva una copia verificada del esquema y los datos, así como el JAR y frontend anteriores.

Después de desplegar, prueba ingreso, carga de Equipo y Proyectos existentes, navegación a Capacidad, edición de una semana y exportación. La reversión de aplicación restaura el JAR y frontend previos sin borrar las tablas aditivas si se usaron. No borres las tablas para revertir una regresión de aplicación.
