# TaskTracker (frontend)

Angular 21 (componentes standalone, signals) + Angular Material. Aplicación de uso personal.

## Acceso

Login local contra el backend (`taskTrackerBack`): usuario y contraseña del propietario, sesión por cookie
`HttpOnly` y token CSRF en cada escritura. El guard (`core/auth.ts`) valida la sesión con `GET auth/session`;
ante un `401` de la API el usuario vuelve a `/acceso` y, tras ingresar, regresa a la pantalla donde estaba.

## Desarrollo

```bash
npm ci --no-audit --no-fund
npm start                 # http://127.0.0.1:4200, proxy a http://127.0.0.1:8081 (proxy.conf.json)
npm run build -- --base-href=/tasktracker/
node --test tests/*.test.cjs
```

Para usar el backend en desarrollo sin https define `TASKTRACKER_COOKIE_SECURE=false` (ver README del backend).

## Diseño

La [identidad visual](VISUAL_IDENTITY.md) usa los tokens claros y oscuros de
[`src/_theme.scss`](src/_theme.scss); Angular Material los consume desde
[`src/styles.scss`](src/styles.scss). Las comparativas de cartera y ficha se
encuentran en [evidencia visual](docs/identidad/README.md).

## Regresión visual

Después de compilar con la base `/tasktracker/`, ejecuta
`npx playwright-core install chromium --only-shell` y `npm run visual`.
Playwright intercepta las peticiones y usa datos ficticios, sin backend ni credenciales.
Se verifican cartera, ficha, Tareas, Equipo, Dashboard, Incidentes, Capacidad y Configuración en
1440 × 920 y 390 × 844, en claro y oscuro. El comando falla si falta la pantalla,
el tema o sus datos, hay infracciones de axe (incluido contraste) o un control
visible mide menos de 44 px en cualquier eje en móvil. Las 32 capturas quedan en
`visual-results/` y en el artefacto de CI `tasktracker-visual`; la comparación es manual.
