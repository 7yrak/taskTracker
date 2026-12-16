/**
 * Colores personalizables de la interfaz: único punto de definición.
 *
 * Cada color es un «token» con un valor de fábrica (el de `src/_theme.scss`). El administrador puede cambiar
 * solo el color base; de él se derivan variables CSS (fondo suave, borde, texto legible, texto sobre el color)
 * ajustadas por código para cumplir contraste WCAG AA, tanto en modo claro como oscuro.
 *
 * La lista de ids debe coincidir con `ThemeController.TOKENS` en el backend. Sin personalización no se
 * define ninguna variable: la aplicación se ve exactamente como el CSS base.
 */
export type TokenGroup = 'brand' | 'palette' | 'legend';

export interface TokenDef {
  id: string;
  group: TokenGroup;
  label: string;
  /** Dónde se ve este color. */
  usage: string;
  light: string;
  dark: string;
}

export const TOKEN_GROUPS: { id: TokenGroup; title: string; hint: string }[] = [
  { id: 'brand', title: 'Marca', hint: 'Identidad de la aplicación: color principal, encabezado y resalte.' },
  { id: 'palette', title: 'Estados y prioridades', hint: 'Paleta de la que toman color los estados de tarea, las prioridades y los indicadores.' },
  { id: 'legend', title: 'Leyenda de Disponibilidad', hint: 'Marcas especiales de la grilla de Capacidad. Los tipos de ausencia (Vacaciones, Licencia…) tienen su color en Configuración › Tipos de ausencia.' },
];

export const TOKENS: TokenDef[] = [
  { id: 'accent', group: 'brand', label: 'Color principal', usage: 'Botones principales, enlaces, selección y logo.', light: '#215B7A', dark: '#8DC9E8' },
  { id: 'header', group: 'brand', label: 'Encabezado', usage: 'Barra superior con el menú.', light: '#FFFFFF', dark: '#162530' },
  { id: 'signal', group: 'brand', label: 'Resalte', usage: 'Subrayado del menú activo, foco de teclado y día actual.', light: '#FFC400', dark: '#FFC400' },
  { id: 'blue', group: 'palette', label: 'Azul', usage: 'Tarea Pendiente, prioridad Media, estado Planificación.', light: '#2563EB', dark: '#60A5FA' },
  { id: 'orange', group: 'palette', label: 'Naranja', usage: 'Tarea En progreso.', light: '#EA580C', dark: '#FB923C' },
  { id: 'purple', group: 'palette', label: 'Morado', usage: 'Tarea En revisión, estado Seguimiento y Control.', light: '#7C3AED', dark: '#A78BFA' },
  { id: 'green', group: 'palette', label: 'Verde', usage: 'Tarea Completada, prioridad Baja, indicadores favorables.', light: '#059669', dark: '#34D399' },
  { id: 'red', group: 'palette', label: 'Rojo', usage: 'Tarea Bloqueada, prioridad Crítica, atrasos y errores.', light: '#DC2626', dark: '#F87171' },
  { id: 'amber', group: 'palette', label: 'Ámbar', usage: 'Prioridad Alta y advertencias.', light: '#D97706', dark: '#FBBF24' },
  { id: 'pink', group: 'palette', label: 'Rosado', usage: 'Acentos secundarios.', light: '#DB2777', dark: '#F472B6' },
  { id: 'gray', group: 'palette', label: 'Gris', usage: 'Elementos neutros o inactivos.', light: '#516575', dark: '#94A3B8' },
  { id: 'holiday', group: 'legend', label: 'Feriado', usage: 'Celdas de feriado en la grilla de Capacidad.', light: '#2563EB', dark: '#60A5FA' },
  { id: 'nonworking', group: 'legend', label: 'No laborable', usage: 'Rayado de fines de semana y días sin jornada.', light: '#C7D4DE', dark: '#3B5262' },
  { id: 'overload', group: 'legend', label: 'Sobrecarga', usage: 'Borde de las celdas con más horas que las disponibles.', light: '#991B1B', dark: '#FCA5A5' },
];

export type Overrides = Record<string, string>;

const HEX = /^#[0-9a-fA-F]{6}$/;
const CARD = { light: '#FFFFFF', dark: '#162530' };
/** Superficie más clara del modo oscuro sobre la que pueden caer los fondos translúcidos: se mide contra ella. */
const RAISED = { light: '#FFFFFF', dark: '#243747' };
const AA_TEXT = 4.5;
const AA_UI = 3;

export function isHex(value: unknown): value is string {
  return typeof value === 'string' && HEX.test(value);
}

type Rgb = [number, number, number];

function toRgb(hex: string): Rgb {
  return [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16)) as Rgb;
}

function toHex(rgb: Rgb): string {
  return '#' + rgb.map(v => Math.round(Math.min(255, Math.max(0, v))).toString(16).padStart(2, '0')).join('').toUpperCase();
}

/** Mezcla `a` con `b`; `amount` es la parte de `b` (0 a 1). */
export function mix(a: string, b: string, amount: number): string {
  const [x, y] = [toRgb(a), toRgb(b)];
  return toHex(x.map((v, i) => v + (y[i] - v) * amount) as Rgb);
}

function luminance(hex: string): number {
  const [r, g, b] = toRgb(hex).map(v => {
    const s = v / 255;
    return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** Razón de contraste WCAG entre dos colores opacos (1 a 21). */
export function contrast(a: string, b: string): number {
  const [x, y] = [luminance(a), luminance(b)];
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

/** Negro o blanco, el que se lea mejor sobre `background`. */
export function inkOn(background: string): string {
  return contrast(background, '#FFFFFF') >= contrast(background, '#101010') ? '#FFFFFF' : '#101010';
}

/** Acerca `color` a `toward` (negro o blanco) hasta alcanzar el contraste mínimo contra `background`. */
export function ensureContrast(color: string, background: string, min: number, toward: string): string {
  let current = color;
  for (let step = 0; step <= 20 && contrast(current, background) < min; step++) current = mix(color, toward, (step + 1) / 20);
  return current;
}

function rgba(hex: string, alpha: number): string {
  const [r, g, b] = toRgb(hex);
  return `rgb(${r} ${g} ${b} / ${Math.round(alpha * 100)}%)`;
}

export interface Check { label: string; ratio: number; min: number; ok: boolean; note?: string }

function check(label: string, ratio: number, min: number, note?: string): Check {
  const rounded = Math.round(ratio * 10) / 10;
  return { label, ratio: rounded, min, ok: rounded >= min, note };
}

interface Derived { vars: Record<string, string>; checks: Check[] }

/** Variables CSS y verificaciones de contraste de un token para el modo indicado. */
export function derive(id: string, hex: string, dark: boolean): Derived {
  const card = dark ? CARD.dark : CARD.light;
  const raised = dark ? RAISED.dark : RAISED.light;
  const toward = dark ? '#FFFFFF' : '#000000';
  const vars: Record<string, string> = {};
  const checks: Check[] = [];
  const text = (color: string, background: string, label: string) => {
    const fixed = ensureContrast(color, background, AA_TEXT, toward);
    checks.push(check(label, contrast(fixed, background), AA_TEXT, fixed !== color ? 'Se ajusta automáticamente para que el texto se lea.' : undefined));
    return fixed;
  };
  switch (id) {
    case 'accent': {
      const base = dark ? ensureContrast(hex, raised, AA_TEXT, toward) : hex;
      const strong = text(hex, dark ? mix(raised, hex, 0.14) : card, 'Texto y enlaces sobre fondo');
      vars['--accent'] = base;
      vars['--accent-bright'] = mix(base, '#FFFFFF', dark ? 0.2 : 0.12);
      vars['--accent-strong'] = dark ? vars['--accent-bright'] : strong;
      vars['--accent-text'] = strong;
      vars['--accent-dim'] = dark ? rgba(hex, 0.14) : mix(hex, '#FFFFFF', 0.88);
      vars['--on-accent'] = inkOn(base);
      checks.push(check('Texto sobre botones', contrast(vars['--on-accent'], base), AA_TEXT));
      break;
    }
    case 'header': {
      const ink = inkOn(hex);
      vars['--header-bg'] = hex;
      vars['--header-fg'] = ink;
      vars['--header-fg-strong'] = ink;
      vars['--header-label'] = ink;
      vars['--header-hover'] = mix(hex, ink, 0.14);
      vars['--header-border'] = mix(hex, ink, 0.25);
      checks.push(check('Texto del menú sobre el encabezado', contrast(ink, hex), AA_TEXT));
      break;
    }
    case 'signal':
      vars['--signal'] = hex;
      vars['--on-signal'] = inkOn(hex);
      checks.push(check('Visibilidad del resalte sobre el fondo', contrast(hex, card), AA_UI, contrast(hex, card) < AA_UI ? 'Muy claro: el foco de teclado podría no verse bien.' : undefined));
      break;
    case 'holiday': {
      const soft = dark ? mix(raised, hex, 0.14) : mix(hex, '#FFFFFF', 0.9);
      vars['--legend-holiday-bg'] = dark ? rgba(hex, 0.14) : soft;
      vars['--legend-holiday-text'] = text(hex, soft, 'Letra F sobre el fondo del feriado');
      break;
    }
    case 'nonworking':
      vars['--legend-nonworking'] = hex;
      checks.push(check('Rayado distinguible del fondo', contrast(hex, dark ? '#1B2B37' : '#F8FAFC'), 1.2, contrast(hex, dark ? '#1B2B37' : '#F8FAFC') < 1.2 ? 'Casi no se distingue del fondo.' : undefined));
      break;
    case 'overload': {
      const fixed = ensureContrast(hex, card, AA_UI, toward);
      vars['--legend-overload'] = fixed;
      checks.push(check('Borde de sobrecarga sobre el fondo', contrast(fixed, card), AA_UI, fixed !== hex ? 'Se ajusta automáticamente para que el borde se vea.' : undefined));
      break;
    }
    default: {
      // Paleta semántica: base, fondo suave, borde y texto legible sobre ese fondo.
      const soft = dark ? mix(raised, hex, 0.14) : mix(hex, '#FFFFFF', 0.92);
      vars[`--${id}`] = dark ? ensureContrast(hex, card, AA_UI, toward) : hex;
      vars[`--${id}-soft`] = dark ? rgba(hex, 0.14) : soft;
      vars[`--${id}-border`] = dark ? rgba(hex, 0.38) : mix(hex, '#FFFFFF', 0.6);
      vars[`--${id}-text`] = text(hex, soft, 'Texto de la etiqueta sobre su fondo');
    }
  }
  return { vars, checks };
}

/** Todas las variables CSS que producen las personalizaciones (ids o valores inválidos se ignoran). */
export function cssVars(overrides: Overrides, dark: boolean): Record<string, string> {
  const vars: Record<string, string> = {};
  for (const token of TOKENS) {
    const value = overrides[token.id];
    if (isHex(value)) Object.assign(vars, derive(token.id, value.toUpperCase(), dark).vars);
  }
  return vars;
}

/** Solo lo que difiere del valor de fábrica del modo actual, con ids y colores válidos. */
export function clean(input: unknown): Overrides {
  const result: Overrides = {};
  if (!input || typeof input !== 'object') return result;
  for (const token of TOKENS) {
    const value = (input as Record<string, unknown>)[token.id];
    if (isHex(value)) result[token.id] = value.toUpperCase();
  }
  return result;
}
