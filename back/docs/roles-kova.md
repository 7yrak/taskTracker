# Roles en instancias KOVA

El perfil `kova` consulta el permiso de la persona en KOVA en cada llamada a `/api/**` (`KovaSecurity.GrantFilter`).

| Rol | Puede |
|---|---|
| OWNER, ADMIN | Todo. |
| MEMBER | Trabajo diario: crear, editar y borrar tareas una a una, editar varias a la vez, proyectos, horas extras y recordatorios. |
| VIEWER | Solo lectura. |

Solo OWNER y ADMIN (`GrantFilter.adminOnly`):

- Borrado masivo (`POST /api/tasks/bulk-delete`) y borrar todas las tareas (`DELETE /api/tasks`).
- Aplicar una carga masiva (`POST /api/tasks/import/apply`, `POST /api/overtime/import/excel`). La vista previa queda abierta.
- Borrar un proyecto (`DELETE /api/projects/{id}`).
- Cualquier cambio en Equipo (`/api/members`: crear, editar, dar de baja, reactivar, borrar, y la carga desde Excel). El tema de colores no existe en KOVA.

Un rechazo por rol responde 403 con la cabecera `X-TaskTracker-Denied: role` y un `message`. La interfaz muestra el mensaje
y **no** cierra la sesión (`endsKovaSession` en `front/src/app/core/kova-auth.ts`). Los demás 401/403 sí la cierran.

La instalación local (perfil por defecto) tiene un único propietario y no usa estos roles.

## Esquema de las instancias KOVA

Las instancias KOVA no corren Flyway (`spring.flyway.enabled=false`) y su esquema lo mantiene Hibernate (`ddl-auto=update`).
Capacidad, Configuración e Incidentes no existen allí (`@Profile("!kova")`). Al arrancar en KOVA, `CatalogService` no
modifica restricciones de la base. `KovaSchemaUpgradeTest` lo verifica sobre una base anterior a V7.
Una columna nueva usada por KOVA debe declarar su valor por defecto en la entidad (como `team_members.active`) para que
`ddl-auto=update` pueda agregarla en tablas con datos.
