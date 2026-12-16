# Colores configurables y carga del equipo por planilla

## 1. Colores configurables

**Dónde:** Configuración › Apariencia › Colores y marca (instalación local). Las instancias KOVA no tienen Configuración ni este endpoint (`@Profile("!kova")`) y siempre usan los colores de fábrica.

### Qué se puede cambiar

| Grupo | Tokens | Efecto |
|---|---|---|
| Marca | `accent`, `header`, `signal` | Color principal (botones, enlaces, selección, logo), barra superior y resalte (menú activo, foco, día actual) |
| Estados y prioridades | `blue`, `orange`, `purple`, `green`, `red`, `amber`, `pink`, `gray` | Paleta de la que toman color los estados de tarea (Pendiente=azul, En progreso=naranja, En revisión=morado, Completada=verde, Bloqueada=rojo) y las prioridades (Baja=verde, Media=azul, Alta=ámbar, Crítica=rojo), más indicadores en dashboard y proyectos |
| Leyenda de Disponibilidad | `holiday`, `nonworking`, `overload` | Feriado, No laborable (rayado) y Sobrecarga (borde) de la grilla de Capacidad |

Los colores de **Vacaciones, Licencia médica, Día administrativo, Permiso o salida y Otra ausencia** y de los **estados de proyecto** ya
eran editables en Configuración › *Tipos de ausencia* y *Estados de proyecto* (tabla `catalog_option`); la pantalla de Apariencia enlaza a ellas.
No se unificaron en un solo almacén para no tocar datos existentes.

### Cómo funciona (un solo mecanismo)

1. `front/src/app/core/theme-tokens.ts` define cada token con su valor de fábrica (claro y oscuro) y deriva las variables CSS
   (`--red`, `--red-soft`, `--red-border`, `--red-text`, `--accent-*`, `--header-*`, `--legend-*`).
2. `ThemeService` carga `GET /api/theme` al entrar, escribe las variables en `<body>` y las recalcula al cambiar de modo claro/oscuro.
   Sin personalización **no se define ninguna variable**: la aplicación se ve exactamente como el CSS base (`src/_theme.scss`).
   Las últimas personalizaciones se guardan en `localStorage` para evitar el parpadeo al recargar y verse también en el login.
3. El backend (`ThemeController`) guarda solo lo que difiere del valor de fábrica en `app_theme(token, hex)` (migración Flyway `V8`, nueva y aditiva),
   valida token y formato `#RRGGBB` y rechaza el resto con 400. `PUT` reemplaza el conjunto completo; `DELETE` restaura de fábrica.
   En instalación local hay un único propietario, así que siempre puede escribir; leer, cualquier usuario autenticado.

### Contraste (accesibilidad)

Cada color se verifica y **se ajusta solo**: el texto derivado se oscurece/aclara hasta cumplir 4,5:1 (3:1 para bordes y resalte) sobre
su fondo, y el texto de los botones elige blanco o negro según el color. La pantalla muestra la razón de contraste y avisa cuando
un color elegido fue corregido. El color base que elige la persona se respeta en fondos, botones y bordes.
Limitación: el control es por color, no sobre cada combinación posible de la app; `npm run visual` (axe) prueba además la app con una paleta personalizada.

### Agregar un color nuevo

1. Agregar el token en `TOKENS` (`theme-tokens.ts`) y, si necesita variables nuevas, un `case` en `derive`.
2. Agregar el id a `ThemeController.TOKENS` (hay una prueba que falla si ambas listas difieren).
3. Usar la variable en el CSS con un respaldo: `var(--legend-nonworking, var(--border))`.

## 2. Cargar el equipo por planilla

**Dónde:** botón «Cargar desde Excel» en *Equipo*, y «Cargar equipo desde Excel» en *Capacidad › Equipo por día / Disponibilidad*. Solo OWNER/ADMIN.

Flujo: descargar plantilla (`GET /api/members/import/template`) → subir `.xlsx` → **revisión por fila**
(`POST /api/members/import/preview`, no guarda nada) → confirmar (`POST /api/members/import/apply`).

- Columnas: **Nombre** y **Correo** obligatorios, **Rol** opcional (lista desplegable con los roles de Configuración; un rol nuevo se agrega al confirmar).
- Validaciones por fila: nombre y correo presentes, correo válido y ≤255, rol ≤60, correo repetido dentro de la planilla.
- El correo identifica a la persona (sin distinguir mayúsculas): si ya existe en Equipo se **omite** (nunca se modifica); si está dada de baja se informa para reactivarla manualmente.
- **Todo o nada** por defecto: con filas con error no se crea nada. La casilla «Cargar solo las filas válidas» (`skipInvalid`) crea las válidas e informa las demás.
- Límite: 300 filas por carga, solo `.xlsx`; el límite de tamaño de archivo es el de Spring multipart.
- Desde Capacidad se ofrece «Agregar al planificador de Disponibilidad» (`addToRoster`, marcada por defecto): agrega a las personas nuevas y a las ya existentes y activas de la planilla a `capacity_roster`, que es lo que hace que aparezcan en esas vistas.
- Todo ocurre en una transacción. No elimina ni modifica personas existentes.

## 3. Diferencias con TaskTracker de Evertec (evtctasktracker)

- Migración: `V8__tema_colores.sql` aquí; `V9` en evtctasktracker (allí `V8` es de usuarios locales).
- Roles: en evtctasktracker se exige OWNER/ADMIN con `RoleGuardFilter`; aquí la instalación local tiene un único propietario y en KOVA la carga del equipo
  se limita con `KovaSecurity.GrantFilter.adminOnly` (`/api/members/**` ya es solo OWNER/ADMIN). `KovaAuth.isAdmin` decide qué botones se muestran.
- Perfil `kova`: sin tema (sin endpoint ni tabla), la carga por Excel funciona en Equipo, el rol es texto libre (no hay catálogo de roles)
  y la opción «agregar al planificador» no existe (Capacidad no corre en KOVA).
