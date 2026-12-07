import { CommonModule } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../../config/api.config';

interface Row {
  number: string; status: string; priority: number | null; assignee: string; summary: string;
  openedAt: string | null; modifiedAt: string | null; targetAt: string | null;
}
interface Incident { row: Row; lastComment: string }
interface Entry { at: string; detail: string; comment: boolean }
interface Diff { field: string; current: string; file: string; manual: boolean }
interface Item { kind: 'NEW' | 'CHANGED' | 'SAME' | 'MISSING'; row: Row; diffs: Diff[]; warnings: string[] }
interface Preview { items: Item[]; warnings: string[] }

const STATUS_LABELS: Record<string, string> = {
  Open: 'Abierto', 'Work In Progress': 'En curso', Reopen: 'Reabierto', Restored: 'Restaurado', Closed: 'Cerrado',
};
const FIELD_LABELS: Record<string, string> = {
  status: 'Estado', priority: 'Prioridad', assignee: 'Responsable', summary: 'Resumen', openedAt: 'Apertura', targetAt: 'Plazo',
};

@Component({
  selector: 'app-incidents',
  imports: [CommonModule, FormsModule, MatButtonModule, MatIconModule],
  templateUrl: './incidents.component.html',
  styleUrl: './incidents.component.scss',
})
export class IncidentsComponent implements OnInit {
  private http = inject(HttpClient);
  private base = `${API_BASE_URL}/production-incidents`;

  readonly fields = FIELD_LABELS;
  incidents = signal<Incident[]>([]);
  filter = signal('OPEN');
  search = signal('');
  error = signal('');
  success = signal('');
  busy = signal(false);

  selected = signal<string | null>(null);
  log = signal<Entry[]>([]);
  assignee = '';
  priority: number | null = null;
  comment = '';

  preview = signal<Preview | null>(null);
  /** Diferencias que se tomarán de la planilla, como "numero|campo". */
  take = new Set<string>();
  skip = new Set<string>();
  close = new Set<string>();

  statuses = computed(() => [...new Set([...Object.keys(STATUS_LABELS), ...this.incidents().map(i => i.row.status)])]);
  counts = computed(() => this.statuses()
    .map(status => ({ status, total: this.incidents().filter(i => i.row.status === status).length }))
    .filter(c => c.total));
  openCount = computed(() => this.incidents().filter(i => this.isOpen(i.row)).length);
  visible = computed(() => {
    const filter = this.filter();
    const text = this.search().trim().toLowerCase();
    return this.incidents().filter(({ row }) =>
      (filter === 'ALL' || (filter === 'OPEN' ? this.isOpen(row) : row.status === filter))
      && (!text || `${row.number} ${row.summary} ${row.assignee}`.toLowerCase().includes(text)));
  });

  ngOnInit() { this.load(); }

  label(status: string) { return STATUS_LABELS[status] ?? status; }
  isOpen(row: Row) { return row.status !== 'Restored' && row.status !== 'Closed'; }
  overdue(row: Row) { return this.isOpen(row) && !!row.targetAt && new Date(row.targetAt) < new Date(); }
  shown(diff: Diff, value: string) { return diff.field === 'status' ? this.label(value) : value; }
  of(kind: Item['kind']) { return this.preview()?.items.filter(i => i.kind === kind) ?? []; }
  flagged() { return this.preview()?.items.filter(i => i.warnings.length) ?? []; }

  private fail(e: unknown) {
    this.error.set((e as HttpErrorResponse)?.error?.message || 'No se pudo completar la operación.');
  }

  private async run(action: () => Promise<void>) {
    this.busy.set(true); this.error.set(''); this.success.set('');
    try { await action(); } catch (e) { this.fail(e); } finally { this.busy.set(false); }
  }

  async load() {
    try { this.incidents.set(await firstValueFrom(this.http.get<Incident[]>(this.base))); }
    catch (e) { this.fail(e); }
  }

  private async openDetail(row: Row) {
    this.assignee = row.assignee; this.priority = row.priority; this.comment = '';
    this.log.set([]);
    this.selected.set(row.number);
    this.log.set(await firstValueFrom(this.http.get<Entry[]>(`${this.base}/${encodeURIComponent(row.number)}/log`)));
  }

  toggle(row: Row) {
    if (this.selected() === row.number) { this.selected.set(null); return; }
    this.run(() => this.openDetail(row));
  }

  private async update(number: string, change: object) {
    await firstValueFrom(this.http.put(`${this.base}/${encodeURIComponent(number)}`, change));
    await this.load();
    const current = this.incidents().find(i => i.row.number === number);
    if (current && this.selected() === number) await this.openDetail(current.row);
  }

  setStatus(row: Row, status: string) { this.run(() => this.update(row.number, { status })); }

  save(row: Row) {
    this.run(() => this.update(row.number, { assignee: this.assignee, priority: this.priority, comment: this.comment }));
  }

  upload(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;
    const body = new FormData();
    body.append('file', file);
    this.run(async () => {
      const preview = await firstValueFrom(this.http.post<Preview>(`${this.base}/preview`, body));
      this.skip.clear(); this.close.clear();
      // Por defecto se toma lo de la planilla, salvo lo que se cambió a mano en el portal.
      this.take = new Set(preview.items.flatMap(i => i.diffs.filter(d => !d.manual).map(d => `${i.row.number}|${d.field}`)));
      this.selected.set(null);
      this.preview.set(preview);
    });
  }

  flip(set: Set<string>, key: string) { if (!set.delete(key)) set.add(key); }

  apply() {
    const items = this.preview()!.items
      .filter(i => i.kind !== 'MISSING' && !this.skip.has(i.row.number))
      .map(i => ({ row: i.row, take: i.diffs.map(d => d.field).filter(f => this.take.has(`${i.row.number}|${f}`)) }));
    this.run(async () => {
      const result = await firstValueFrom(this.http.post<{ created: number; updated: number; closed: number }>(
        `${this.base}/apply`, { items, close: [...this.close] }));
      this.preview.set(null);
      await this.load();
      this.success.set(`Carga aplicada: ${result.created} nuevos, ${result.updated} actualizados, ${result.closed} cerrados.`);
    });
  }
}
