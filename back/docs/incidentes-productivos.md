# Incidentes productivos

Sección `/incidentes` (no disponible en instancias KOVA). Carga la exportación de la mesa de servicio: hoja `Incident List` (o la primera), columnas `Incident #`, `Status` y `Summary` obligatorias; `Open Date`, `Last Modified Date`, `Priority`, `Assignee` y `Service Target` opcionales.

- Cargar la planilla primero compara; no guarda nada hasta «Aplicar».
- Cada diferencia se elige por campo. Lo cambiado a mano en el portal queda sin marcar.
- Los abiertos que no vienen en la planilla se mantienen, salvo que se marquen para cerrar.
- La fecha de última modificación se actualiza sola.
- El responsable se elige entre las personas de Equipo. Al cargar, se enlaza solo si el nombre coincide sin dudas (nombre y apellido); si no, queda el texto de la planilla.

El esquema está en `V5__incidentes_productivos.sql` (tablas `prod_incident` y `prod_incident_log`).
