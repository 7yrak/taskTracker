# Evidencia visual · TaskTracker corporativo

[Comparativas y auditoría de las pantallas restantes](restantes/README.md)

Capturas de Chromium a 1440 × 920 y 390 × 844 CSS px. «Antes» corresponde a
`origin/main` (`5065dbd`); «después», a la rama de identidad. Se usó el mismo
juego de proyectos y tareas ficticios, con respuestas de API y sesión simuladas
en localhost. No se probó el portal ni se desplegó.

| Vista | Escritorio claro | Escritorio oscuro | 390 px claro | 390 px oscuro |
| --- | --- | --- | --- | --- |
| Cartera | [Antes](./antes-cartera-escritorio-claro.png) · [Después](./despues-cartera-escritorio-claro.png) | [Antes](./antes-cartera-escritorio-oscuro.png) · [Después](./despues-cartera-escritorio-oscuro.png) | [Antes](./antes-cartera-390-claro.png) · [Después](./despues-cartera-390-claro.png) | [Antes](./antes-cartera-390-oscuro.png) · [Después](./despues-cartera-390-oscuro.png) |
| Ficha · resumen | [Antes](./antes-proyecto-escritorio-claro.png) · [Después](./despues-proyecto-escritorio-claro.png) | [Antes](./antes-proyecto-escritorio-oscuro.png) · [Después](./despues-proyecto-escritorio-oscuro.png) | [Antes](./antes-proyecto-390-claro.png) · [Después](./despues-proyecto-390-claro.png) | [Antes](./antes-proyecto-390-oscuro.png) · [Después](./despues-proyecto-390-oscuro.png) |
| Ficha · pestaña Tareas | [Antes](./antes-proyecto-tareas-escritorio-claro.png) · [Después](./despues-proyecto-tareas-escritorio-claro.png) | [Antes](./antes-proyecto-tareas-escritorio-oscuro.png) · [Después](./despues-proyecto-tareas-escritorio-oscuro.png) | [Antes](./antes-proyecto-tareas-390-claro.png) · [Después](./despues-proyecto-tareas-390-claro.png) | [Antes](./antes-proyecto-tareas-390-oscuro.png) · [Después](./despues-proyecto-tareas-390-oscuro.png) |
| Dashboard | [Antes](./antes-dashboard-escritorio-claro.png) · [Después](./despues-dashboard-escritorio-claro.png) | [Antes](./antes-dashboard-escritorio-oscuro.png) · [Después](./despues-dashboard-escritorio-oscuro.png) | [Antes](./antes-dashboard-390-claro.png) · [Después](./despues-dashboard-390-claro.png) | [Antes](./antes-dashboard-390-oscuro.png) · [Después](./despues-dashboard-390-oscuro.png) |
| Tareas | [Antes](./antes-tareas-escritorio-claro.png) · [Después](./despues-tareas-escritorio-claro.png) | [Antes](./antes-tareas-escritorio-oscuro.png) · [Después](./despues-tareas-escritorio-oscuro.png) | [Antes](./antes-tareas-390-claro.png) · [Después](./despues-tareas-390-claro.png) | [Antes](./antes-tareas-390-oscuro.png) · [Después](./despues-tareas-390-oscuro.png) |

## Verificación

- Node 22: **9/9** pruebas existentes. Build de producción para `/tasktracker/`:
  **831,73 kB** iniciales, **180,03 kB** estimados de transferencia; advertencias
  de dependencias CommonJS preexistentes.
- axe-core 4.12: **20 auditorías de las vistas capturadas y 20 adicionales
  (acceso local, equipo, incidentes, horas extras y recordatorios), 0 infracciones**.
  Se comprobó además que la
  fila de tarea mide 52 px y que la acción de la cabecera abre el diálogo de
  creación desde Tareas.
- Contraste de la señal amarilla sobre tinta: **11,33:1**. Se comprobó la carga
  local de ambos subconjuntos de IBM Plex Sans y que la aplicación no hizo
  peticiones a otros hosts durante las verificaciones.

## Qué revisar

- En `/projects`, comparar la densidad, la diferencia entre avance real y
  esperado, el filtro existente y la primera columna fija en móvil.
- En la ficha, revisar la pestaña Tareas: círculo, triángulo, cuadrado rayado y
  fecha de hoy. Comprobar que `+ Tarea` sigue en la cabecera al hacer scroll.
- La acción de cabecera conserva el recorrido existente: conduce a Tareas
  desde las demás vistas, y en Tareas abre el diálogo. No se cambiaron rutas,
  API, permisos ni autenticación.
