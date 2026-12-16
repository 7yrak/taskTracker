import { ChangeDetectorRef, Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpParams } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../../config/api.config';
import { CatalogOption, CatalogService } from '../../services/catalog.service';
import { REGIONS } from '../../shared/regions';
import { KovaAuth } from '../../core/kova-auth';
import { ThemeSettingsComponent } from './theme-settings.component';

interface Section { id: string; title: string; hint: string; color?: boolean; letter?: boolean }
interface Holiday { date: string; region: string; label: string; manual: boolean }
interface ProjectRow { id: number; name: string; hours: number | null; startsOn: string; saved: boolean }
interface Setup { today: string; projects: { id: number; name: string; effortMinutes: number | null; startsOn: string | null; closed: boolean }[] }

const FIXED = 'Puedes agregar valores. Los que trae el sistema se renombran, ordenan u ocultan, pero no se borran.';

@Component({ selector: 'app-settings', imports: [FormsModule, ThemeSettingsComponent], templateUrl: './settings.component.html', styleUrl: './settings.component.scss' })
export class SettingsComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly cdr = inject(ChangeDetectorRef);
  private readonly auth = inject(KovaAuth);
  private readonly catalogs = inject(CatalogService);
  private readonly capacity = `${API_BASE_URL}/capacity`;

  private readonly allSections: { group: string; items: Section[] }[] = [
    { group: 'Proyectos y tareas', items: [
      { id: 'PROJECT_STATUS', title: 'Estados de proyecto', hint: `${FIXED} Un estado nuevo cuenta como proyecto activo.`, color: true },
      { id: 'TASK_STATUS', title: 'Estados de tarea', hint: `${FIXED} Un estado nuevo cuenta como tarea sin terminar.` },
      { id: 'PRIORITY', title: 'Prioridades', hint: `${FIXED}` },
    ] },
    { group: 'Recordatorios', items: [
      { id: 'REMINDER_STATUS', title: 'Estados de recordatorio', hint: FIXED },
    ] },
    { group: 'Equipo y capacidad', items: [
      { id: 'ROLE', title: 'Roles del equipo', hint: 'Al renombrar un rol, se actualiza en las personas que lo tienen.' },
      { id: 'ABSENCE_TYPE', title: 'Tipos de ausencia', hint: 'La letra y el color son los que se ven en la grilla de Capacidad.', color: true, letter: true },
      { id: 'week', title: 'Jornada base', hint: 'Horas por día para quienes no tienen una jornada propia. Cambiarla recalcula las horas disponibles, también las pasadas.' },
      { id: 'holidays', title: 'Feriados excepcionales', hint: 'Los feriados de Chile se calculan solos. Aquí van solo los extraordinarios, como elecciones.' },
      { id: 'hours', title: 'Horas por proyecto', hint: 'Horas totales y fecha de inicio que usa Capacidad para el avance y el término estimado.' },
    ] },
    { group: 'Apariencia', items: [
      { id: 'theme', title: 'Colores y marca', hint: '' },
    ] },
  ];
  /** Apariencia es global: solo la ven quienes pueden cambiarla. */
  readonly sections = this.allSections.filter(g => g.group !== 'Apariencia' || this.auth.isAdmin());
  readonly days = ['Lunes', 'Martes', 'Miércoles', 'Jueves', 'Viernes', 'Sábado', 'Domingo'];
  readonly regions = REGIONS;

  readonly section = signal<Section>(this.sections[0].items[0]);

  openById(id: string) {
    const target = this.sections.flatMap(g => g.items).find(s => s.id === id);
    if (target) return this.open(target);
    return undefined;
  }
  readonly error = signal('');
  readonly message = signal('');
  readonly busy = signal(false);

  rows: CatalogOption[] = [];
  draft = this.emptyDraft();
  week: number[] = [];
  year = new Date().getFullYear();
  holidays: Holiday[] = [];
  holiday = { date: '', label: '', region: 'CL' };
  projects: ProjectRow[] = [];

  ngOnInit() { void this.open(this.section()); }

  isCatalog() { return !['week', 'holidays', 'hours', 'theme'].includes(this.section().id); }
  weekTotal() { return Math.round(this.week.reduce((total, hours) => total + (Number(hours) || 0), 0) * 100) / 100; }
  regionName(code: string) { return code === 'CL' ? 'Todo Chile' : this.regions.find(r => r[0] === code)?.[1] ?? code; }

  open(section: Section) {
    this.section.set(section);
    this.draft = this.emptyDraft();
    this.rows = [];
    return this.run(() => this.read(), '', false);
  }

  add() {
    return this.run(async () => {
      await firstValueFrom(this.http.post(this.catalogUrl(), this.body(this.draft)));
      this.draft = this.emptyDraft();
    }, 'Opción agregada.');
  }

  save(row: CatalogOption) {
    return this.run(() => this.update(row.code, { ...this.body(row), active: row.active }), 'Cambios guardados.');
  }

  toggle(row: CatalogOption, active: boolean) {
    // Se refleja de inmediato; si el servidor lo rechaza, la relectura devuelve la casilla a su estado.
    row.active = active;
    return this.run(() => this.update(row.code, { active }), active ? 'Ahora se muestra.' : 'Quedó oculto en los selectores.');
  }

  move(index: number, step: number) {
    const rows = [...this.rows];
    const [row] = rows.splice(index, 1);
    rows.splice(index + step, 0, row);
    return this.run(async () => {
      for (const [position, option] of rows.entries()) await this.update(option.code, { sortOrder: position + 1 });
    }, 'Orden guardado.');
  }

  remove(row: CatalogOption) {
    return this.run(() => firstValueFrom(this.http.delete(this.catalogUrl(), { params: this.code(row.code) })), 'Opción borrada.');
  }

  saveWeek() {
    const minutes = this.week.map(hours => Math.round((Number(hours) || 0) * 60));
    return this.run(() => firstValueFrom(this.http.put(`${this.capacity}/default-week`, minutes)), 'Jornada base guardada.');
  }

  reloadHolidays() { return this.run(() => this.read(), '', false); }

  addHoliday() {
    return this.run(async () => {
      await firstValueFrom(this.http.put(`${this.capacity}/holidays`, this.holiday));
      this.year = Number(this.holiday.date.slice(0, 4));
      this.holiday = { date: '', label: '', region: 'CL' };
    }, 'Feriado agregado.');
  }

  removeHoliday(holiday: Holiday) {
    const params = { date: holiday.date, region: holiday.region };
    return this.run(() => firstValueFrom(this.http.delete(`${this.capacity}/holidays`, { params })), 'Feriado borrado.');
  }

  saveHours(project: ProjectRow) {
    if (!project.hours || !project.startsOn) {
      this.message.set('');
      this.error.set('Ingresa las horas y la fecha de inicio.');
      return;
    }
    const body = { effortMinutes: Math.round(project.hours * 60), startsOn: project.startsOn };
    return this.run(() => firstValueFrom(this.http.put(`${this.capacity}/project/${project.id}`, body)), `Horas de ${project.name} guardadas.`);
  }

  clearHours(project: ProjectRow) {
    return this.run(() => firstValueFrom(this.http.delete(`${this.capacity}/project/${project.id}`)), `Se quitaron las horas de ${project.name}.`);
  }

  private emptyDraft() { return { label: '', color: '#94a3b8', letter: '' }; }
  private catalogUrl() { return `${this.catalogs.url}/${this.section().id}`; }
  private code(code: string) { return new HttpParams().set('code', code); }
  private update(code: string, change: object) {
    return firstValueFrom(this.http.put(this.catalogUrl(), change, { params: this.code(code) }));
  }
  private body(option: { label: string; color: string; letter: string }) {
    return { label: option.label, color: this.section().color ? option.color : null, letter: this.section().letter ? option.letter : null };
  }

  private async read() {
    const id = this.section().id;
    if (id === 'theme') return;
    if (id === 'week') {
      const minutes = await firstValueFrom(this.http.get<number[]>(`${this.capacity}/default-week`));
      this.week = minutes.map(value => value / 60);
    } else if (id === 'holidays') {
      const all = await firstValueFrom(this.http.get<Holiday[]>(`${this.capacity}/holidays`, { params: { year: this.year } }));
      this.holidays = all.filter(h => h.manual);
    } else if (id === 'hours') {
      const setup = await firstValueFrom(this.http.get<Setup>(`${this.capacity}/setup`));
      this.projects = setup.projects.filter(p => !p.closed).map(p => ({
        id: p.id, name: p.name, hours: p.effortMinutes === null ? null : p.effortMinutes / 60,
        startsOn: p.startsOn ?? setup.today, saved: p.effortMinutes !== null,
      }));
    } else {
      await this.catalogs.load();
      this.rows = this.catalogs.options().filter(o => o.catalog === id).map(o => ({ ...o, color: o.color || '#94a3b8' }));
    }
  }

  // Tras un error se vuelve a leer para que la pantalla muestre lo que realmente quedó guardado.
  private async run(action: () => Promise<unknown>, done: string, reread = true) {
    this.busy.set(true);
    this.error.set('');
    this.message.set('');
    try {
      await action();
      if (reread) await this.read();
      this.message.set(done);
    } catch (e) {
      this.error.set((e as { error?: { message?: string } }).error?.message ?? 'No se pudo completar la operación.');
      if (reread) await this.read().catch(() => undefined);
    } finally {
      this.busy.set(false);
      this.cdr.markForCheck();
    }
  }
}
