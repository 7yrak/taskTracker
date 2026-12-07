import { Component, EventEmitter, Input, OnChanges, Output, SimpleChanges, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../../config/api.config';

export interface ProjectDetail {
  project: { id: number; name: string; effortMinutes: number | null; startsOn: string | null };
  today: string; past: number; future: number; remaining: number; excess: number; finish: string | null; fullWeekMinutes: number;
  members: { memberId: number; name: string; pastMinutes: number; futureMinutes: number; percentToday: number }[];
  months: { month: string; pastMinutes: number; futureMinutes: number; byMember: Record<number, number> }[];
  weeks: { week: string; pastMinutes: number; futureMinutes: number }[];
  periods: { rangeId: number; memberId: number; name: string; startsOn: string; endsOn: string; percent: number; minutes: number }[];
}
interface Point { week: string; x: number; y: number; total: number; added: number; future: boolean }
interface Chart { points: Point[]; done: string; planned: string; target: number | null; ticks: { y: number; label: string }[]; labels: { x: number; label: string }[]; slot: number }

const W = 900, H = 240, LEFT = 56, RIGHT = 12, TOP = 14, BOTTOM = 28;

@Component({
  selector: 'app-project-view', imports: [CommonModule, FormsModule],
  templateUrl: './project-view.component.html', styleUrls: ['./capacity.component.scss', './project-view.component.scss'],
})
export class ProjectViewComponent implements OnChanges {
  private readonly http = inject(HttpClient);
  private readonly api = API_BASE_URL + '/capacity';
  private req = 0;

  @Input() projects: { id: number; name: string }[] = [];
  @Input() people: { id: number; name: string; active: boolean }[] = [];
  @Input() projectId = 0;
  @Input() color = '#2f6fed';
  @Output() projectIdChange = new EventEmitter<number>();
  @Output() openCalendar = new EventEmitter<string>();

  readonly detail = signal<ProjectDetail | null>(null);
  readonly error = signal(''); readonly message = signal(''); readonly working = signal(false);
  readonly hover = signal<Point | null>(null);
  chart: Chart | null = null;
  hoursTotal: number | null = null; startsOn = '';
  newPerson = 0; from = ''; to = ''; percent = 100;
  readonly width = W; readonly height = H; readonly left = LEFT; readonly right = W - RIGHT; readonly base = H - BOTTOM;

  ngOnChanges(changes: SimpleChanges) {
    if (changes['projectId']) { this.message.set(''); void this.load(); }
  }

  select(id: number) { this.projectIdChange.emit(id); }

  private async load() {
    const n = ++this.req;
    this.error.set(''); this.hover.set(null);
    if (!this.projectId) { this.detail.set(null); return; }
    try {
      const d = await firstValueFrom(this.http.get<ProjectDetail>(this.api + '/project/' + this.projectId + '/detail'));
      if (n !== this.req) return;
      this.chart = this.build(d);
      this.hoursTotal = d.project.effortMinutes === null ? null : d.project.effortMinutes / 60;
      this.startsOn = d.project.startsOn ?? d.periods[0]?.startsOn ?? d.today;
      this.from = this.from || d.today;
      this.to = this.to || this.add(d.today, 27);
      this.detail.set(d);
    } catch (e) { if (n === this.req) { this.detail.set(null); this.fail(e); } }
  }

  private fail(e: unknown) {
    this.error.set((e as { error?: { message?: string } | null })?.error?.message || 'No se pudo completar la operación.');
  }

  private async act(action: () => Promise<unknown>, done: string) {
    if (this.working()) return;
    this.working.set(true); this.error.set(''); this.message.set('');
    try { await action(); await this.load(); this.message.set(done); }
    catch (e) { this.fail(e); }
    finally { this.working.set(false); }
  }

  saveHours() {
    if (!this.hoursTotal || !this.startsOn) { this.error.set('Ingresa las horas del proyecto y su fecha de inicio.'); return; }
    return this.act(() => firstValueFrom(this.http.put(this.api + '/project/' + this.projectId,
      { effortMinutes: Math.round(this.hoursTotal! * 60), startsOn: this.startsOn })), 'Horas totales guardadas.');
  }

  assign() {
    const pct = Number(this.percent);
    if (!this.newPerson || !this.from || !this.to || this.to < this.from || !Number.isInteger(pct) || pct < 1 || pct > 100) {
      this.error.set('Elige persona, un período válido y un porcentaje entero entre 1 y 100.'); return;
    }
    return this.act(() => firstValueFrom(this.http.put(this.api + '/people/' + this.newPerson + '/ranges',
      { projectId: this.projectId, from: this.from, to: this.to, percent: pct })), 'Asignación guardada.');
  }

  add(date: string, days: number) {
    const d = new Date(date + 'T12:00:00Z'); d.setUTCDate(d.getUTCDate() + days);
    return d.toISOString().slice(0, 10);
  }
  hours(minutes: number) { return new Intl.NumberFormat('es-CL', { maximumFractionDigits: 1 }).format(minutes / 60) + ' h'; }
  fmt(s: string) { return new Date(s + 'T12:00:00Z').toLocaleDateString('es-CL', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' }); }
  monthName(m: string) { return new Date(m + '-15T12:00:00Z').toLocaleDateString('es-CL', { month: 'short', year: 'numeric', timeZone: 'UTC' }); }
  isPastMonth(d: ProjectDetail, month: string) { return month < d.today.slice(0, 7); }
  periodsOf(d: ProjectDetail, memberId: number) { return d.periods.filter(p => p.memberId === memberId); }
  share(d: ProjectDetail, minutes: number) { const all = d.past + d.future; return all ? Math.round(minutes * 100 / all) : 0; }
  pct(d: ProjectDetail, minutes: number) {
    const total = d.project.effortMinutes || d.past + d.future;
    return total ? Math.min(100, minutes * 100 / total) : 0;
  }

  /** Una frase que responde si las horas alcanzan, faltan o sobran. */
  status(d: ProjectDetail): { tone: 'ok' | 'warn' | 'over' | 'none'; text: string } {
    if (!d.project.effortMinutes) return { tone: 'none', text: 'Sin horas totales definidas: ingrésalas abajo para saber si lo asignado alcanza.' };
    if (d.excess > 0) return { tone: 'over', text: 'Asignaste ' + this.hours(d.excess) + ' más que el total del proyecto.' + (d.finish ? ' Las horas se completan el ' + this.fmt(d.finish) + '.' : '') };
    if (d.remaining > 0) {
      const weeks = d.fullWeekMinutes ? Math.ceil(d.remaining * 10 / d.fullWeekMinutes) / 10 : 0;
      return { tone: 'warn', text: 'Faltan ' + this.hours(d.remaining) + ' por asignar: equivale a una persona al 100% durante ' + new Intl.NumberFormat('es-CL').format(weeks) + ' semanas.' };
    }
    return { tone: 'ok', text: 'Las horas quedan cubiertas' + (d.finish ? ' y se completan el ' + this.fmt(d.finish) : '') + '.' };
  }

  /** Horas acumuladas semana a semana contra el total del proyecto. */
  private build(d: ProjectDetail): Chart | null {
    if (!d.weeks.length || !(d.past + d.future)) return null;
    const max = Math.max(d.past + d.future, d.project.effortMinutes ?? 0) / 60;
    const raw = max / 4, power = Math.pow(10, Math.floor(Math.log10(raw || 1)));
    const step = [1, 2, 2.5, 5, 10].map(k => k * power).find(k => k >= raw) ?? power * 10;
    const top = Math.ceil(max / step) * step || step;
    const slot = (W - LEFT - RIGHT) / d.weeks.length;
    const y = (hours: number) => TOP + (H - TOP - BOTTOM) * (1 - hours / top);
    let total = 0;
    const points = d.weeks.map((w, i) => {
      total += w.pastMinutes + w.futureMinutes;
      return { week: w.week, x: LEFT + slot * (i + 0.5), y: y(total / 60), total, added: w.pastMinutes + w.futureMinutes, future: w.week > d.today };
    });
    const line = (list: Point[]) => list.map(p => p.x.toFixed(1) + ',' + p.y.toFixed(1)).join(' ');
    const split = points.filter(p => !p.future).length;
    const every = Math.max(1, Math.ceil(points.length / 8));
    return {
      points, slot,
      done: line(points.slice(0, split)),
      planned: line(points.slice(Math.max(0, split - 1))),
      target: d.project.effortMinutes ? y(d.project.effortMinutes / 60) : null,
      ticks: Array.from({ length: Math.round(top / step) + 1 }, (_, i) => ({ y: y(i * step), label: new Intl.NumberFormat('es-CL').format(i * step) })),
      labels: points.filter((_, i) => i % every === 0).map(p => ({ x: p.x, label: new Date(p.week + 'T12:00:00Z').toLocaleDateString('es-CL', { day: 'numeric', month: 'short', timeZone: 'UTC' }) })),
    };
  }
}
