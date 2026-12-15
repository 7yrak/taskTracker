# TaskTracker: identidad visual

Azul atlántico y hielo, con superficies neutras y bordes planos. El amarillo de
señal `#FFC400` usa tinta `#161616`: se reserva para hoy, navegación activa y foco.

Los tokens de marca, tipografía, bordes, radios y semáforo viven en
[`src/_theme.scss`](src/_theme.scss). Controles de 6 px, paneles de 8 px y filas de
52 px en cartera y ficha de proyecto. El semáforo no depende solo del color:
círculo al día, triángulo en riesgo y cuadrado rayado en atraso. Los estados de
éxito, advertencia, error y las series de gráficos conservan su significado.

IBM Plex Sans para la interfaz e IBM Plex Mono para códigos e identificadores:
[`@fontsource/ibm-plex-sans@5.3.1`](https://www.npmjs.com/package/@fontsource/ibm-plex-sans/v/5.3.1)
y [`@fontsource/ibm-plex-mono@5.3.2`](https://www.npmjs.com/package/@fontsource/ibm-plex-mono/v/5.3.2).
Se sirven WOFF2 locales, latin y latin-ext, con `font-display: swap`.
Las licencias OFL y Apache de las fuentes e iconos están en
[`public/licenses/`](public/licenses/). No se solicitan fuentes ni iconos a un CDN.

El acceso habitual continúa usando la sesión común de Authelia. Esta identidad no introduce una cuenta, contraseña ni formulario adicional. El piloto TaskTracker comparte la familia de TaskTracker. Las tarjetas de productos de KOVA deben representar la identidad del producto enlazado.

Las descargas conservan esta identidad sobre papel blanco: encabezado azul profundo `#0c2e42`, tablas azul atlántico `#0369a1`, acento hielo `#38bdf8` y filas alternadas `#f0f9ff`. `src/app/shared/report-pdf.ts` centraliza el formato PDF de tareas, horas extras y seguimiento. Los informes tienen texto seleccionable, encabezados repetidos, filas sin cortes cuando caben en una página y numeración final de páginas. El tema de la aplicación no cambia los colores del documento impreso.

La vista de tareas descarga `.xlsx` mediante `POST /api/tasks/export/view`; requiere publicar también el backend correspondiente. La selección envía identificadores en el orden de la vista y su nivel de jerarquía. Se mantiene separado el CSV de respaldo compatible con la importación existente.

La ficha `/projects/:id` conserva la paleta del producto en las métricas, pestañas, acciones y edición en lote, con los mismos tokens en ambos temas y móvil. El color elegido para cada proyecto se conserva como marca propia del documento/proyecto. La selección en lote se limita a las tareas ejecutables visibles; los grupos derivan sus valores desde sus subtareas. El diálogo muestra los campos elegidos y las tareas antes de guardar.
