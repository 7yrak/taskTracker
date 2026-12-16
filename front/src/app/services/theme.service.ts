import { HttpClient } from '@angular/common/http';
import { Injectable, signal, effect, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../config/api.config';
import { KovaAuth } from '../core/kova-auth';
import { clean, cssVars, Overrides } from '../core/theme-tokens';

const CACHE_KEY = 'theme-custom';

@Injectable({ providedIn: 'root' })
export class ThemeService {
  private readonly http = inject(HttpClient);
  private readonly kova = inject(KovaAuth);
  private readonly url = `${API_BASE_URL}/theme`;
  isDark = signal<boolean>(this.loadPreference());
  /** Colores personalizados vigentes (solo los que difieren de los de fábrica). */
  readonly custom = signal<Overrides>(this.cached());
  /** Variables que este servicio puso en <body>, para poder quitarlas al restaurar. */
  private applied: string[] = [];

  constructor() {
    this.applyTheme(this.isDark());
    effect(() => {
      this.applyTheme(this.isDark());
      localStorage.setItem('theme', this.isDark() ? 'dark' : 'light');
    });
    // Se reaplica al cambiar de modo o de colores: los derivados dependen del modo.
    effect(() => this.applyColors(this.custom(), this.isDark()));
  }

  toggle(): void {
    this.isDark.update(v => !v);
  }

  /** Lee los colores del servidor (tras iniciar sesión). Si falla, quedan los últimos conocidos. */
  async load(): Promise<void> {
    if (this.kova.pilot) return; // Las instancias KOVA no tienen Configuración ni tabla de tema.
    try {
      this.set(clean(await firstValueFrom(this.http.get<Overrides>(this.url))));
    } catch {
      // Servidor anterior o sin acceso: se mantiene lo que había.
    }
  }

  async save(colors: Overrides): Promise<void> {
    const saved = clean(await firstValueFrom(this.http.put<Overrides>(this.url, clean(colors))));
    this.set(saved);
  }

  async reset(): Promise<void> {
    await firstValueFrom(this.http.delete<void>(this.url));
    this.set({});
  }

  private set(colors: Overrides) {
    this.custom.set(colors);
    try { localStorage.setItem(CACHE_KEY, JSON.stringify(colors)); } catch { /* sin almacenamiento */ }
  }

  private cached(): Overrides {
    try { return clean(JSON.parse(localStorage.getItem(CACHE_KEY) ?? '{}')); } catch { return {}; }
  }

  private applyColors(colors: Overrides, dark: boolean): void {
    const style = document.body.style;
    for (const name of this.applied) style.removeProperty(name);
    const vars = cssVars(colors, dark);
    for (const [name, value] of Object.entries(vars)) style.setProperty(name, value);
    this.applied = Object.keys(vars);
  }

  private loadPreference(): boolean {
    const saved = localStorage.getItem('theme');
    if (saved) return saved === 'dark';
    return window.matchMedia('(prefers-color-scheme: dark)').matches;
  }

  private applyTheme(dark: boolean): void {
    document.body.classList.toggle('dark-theme', dark);
  }
}
