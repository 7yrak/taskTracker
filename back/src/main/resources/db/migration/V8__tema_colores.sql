-- Colores personalizados de la interfaz. Solo guarda lo que se cambia; los valores de fábrica viven en la aplicación.
-- Idempotente: no toca ninguna tabla existente.
CREATE TABLE IF NOT EXISTS app_theme (
  token varchar(40) PRIMARY KEY,
  hex varchar(7) NOT NULL,
  updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP
);
