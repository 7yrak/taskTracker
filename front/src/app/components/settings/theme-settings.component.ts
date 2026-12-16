import { ChangeDetectionStrategy, Component, computed, inject, output, signal } from '@angular/core';
import { ThemeService } from '../../services/theme.service';
import { Check, TOKEN_GROUPS, TOKENS, TokenDef, cssVars, derive, isHex, Overrides } from '../../core/theme-tokens';

/** Apariencia: colores de marca, paleta de estados y leyenda de Disponibilidad, con vista previa y contraste. */
@Component({
  selector: 'app-theme-settings',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './theme-settings.component.html',
  styleUrl: './theme-settings.component.scss',
})
export class ThemeSettingsComponent {
  private readonly theme = inject(ThemeService);
  /** Pide a Configuración abrir otra sección (por ejemplo, Tipos de ausencia). */
  readonly goto = output<string>();

  readonly groups = TOKEN_GROUPS.map(group => ({ ...group, tokens: TOKENS.filter(t => t.group === group.id) }));
  readonly draft = signal<Overrides>({ ...this.theme.custom() });
  readonly busy = signal(false);
  readonly error = signal('');
  readonly message = signal('');
  readonly confirmingReset = signal(false);
  /** Texto escrito a mano mientras no es un hexadecimal completo. */
  readonly typing = signal<Record<string, string>>({});

  readonly dark = this.theme.isDark;
  readonly dirty = computed(() => JSON.stringify(this.sorted(this.draft())) !== JSON.stringify(this.sorted(this.theme.custom())));
  readonly customized = computed(() => Object.keys(this.draft()).length > 0 || Object.keys(this.theme.custom()).length > 0);
  readonly previewVars = computed(() => cssVars(this.draft(), this.dark()));
  /** Contraste por token, calculado sobre el color elegido (o el de fábrica). */
  readonly checks = computed(() => {
    const result: Record<string, Check[]> = {};
    for (const token of TOKENS) {
      const checks = derive(token.id, this.value(token), this.dark()).checks;
      // Los valores de fábrica no se critican: solo se avisa de lo que la persona cambió.
      result[token.id] = this.changed(token) ? checks : checks.map(c => ({ ...c, ok: true, note: undefined }));
    }
    return result;
  });
  readonly problems = computed(() => TOKENS.filter(t => (this.checks()[t.id] ?? []).some(c => !c.ok)).length);

  defaultOf(token: TokenDef): string { return (this.dark() ? token.dark : token.light).toUpperCase(); }
  value(token: TokenDef): string { return this.draft()[token.id] ?? this.defaultOf(token); }
  changed(token: TokenDef): boolean { return token.id in this.draft(); }
  shown(token: TokenDef): string { return this.typing()[token.id] ?? this.value(token); }

  pick(token: TokenDef, raw: string) {
    this.typing.update(t => { const { [token.id]: _, ...rest } = t; return rest; });
    if (!isHex(raw)) return;
    const hex = raw.toUpperCase();
    this.draft.update(d => {
      const next = { ...d };
      if (hex === this.defaultOf(token)) delete next[token.id]; else next[token.id] = hex;
      return next;
    });
    this.message.set('');
  }

  type(token: TokenDef, raw: string) {
    const text = raw.startsWith('#') ? raw : '#' + raw;
    if (isHex(text)) this.pick(token, text);
    else this.typing.update(t => ({ ...t, [token.id]: raw }));
  }

  restore(token: TokenDef) { this.pick(token, this.defaultOf(token)); }

  discard() {
    this.draft.set({ ...this.theme.custom() });
    this.typing.set({});
    this.error.set('');
    this.message.set('');
  }

  async save() {
    await this.run(() => this.theme.save(this.draft()), 'Colores guardados para todos los usuarios.');
    this.draft.set({ ...this.theme.custom() });
  }

  async resetAll() {
    this.confirmingReset.set(false);
    await this.run(() => this.theme.reset(), 'Se restauraron los colores de fábrica.');
    this.draft.set({});
  }

  private async run(action: () => Promise<void>, done: string) {
    this.busy.set(true);
    this.error.set('');
    this.message.set('');
    try {
      await action();
      this.message.set(done);
    } catch (e) {
      this.error.set((e as { error?: { message?: string } }).error?.message ?? 'No se pudieron guardar los colores.');
    } finally {
      this.busy.set(false);
    }
  }

  private sorted(colors: Overrides) { return Object.entries(colors).sort(([a], [b]) => a.localeCompare(b)); }
}
