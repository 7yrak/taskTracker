import { CommonModule } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../../config/api.config';
import { Member } from '../../models/member.model';
import { MemberService } from '../../services/member.service';

interface Row {
  number: string; status: string; priority: number | null; assignee: string; summary: string;
  openedAt: string | null; modifiedAt: string | null; targetAt: string | null;
}
interface Incident { row: Row; lastComment: string; assigneeId: number | null }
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

type Quick = 'OPEN' | 'OVERDUE' | 'UNASSIGNED' | 'HIGH' | 'DONE' | 'ALL';
type Sort = 'number' | 'status' | 'priority' | 'assignee' | 'openedAt' | 'targetAt';

const isOpen = (row: Row) => row.status !== 'Restored' && row.status !== 'Closed';
const isOverdue = (row: Row) => isOpen(row) && !!row.targetAt && new Date(row.targetAt) < new Date();
const QUICK: { id: Quick; label: string; icon: string; match: (row: Row) => boolean }[] = [
  { id: 'OPEN', label: 'Abiertos', icon: 'pending_actions', match: isOpen },
  { id: 'OVERDUE', label: 'Plazo vencido', icon: 'alarm', match: isOverdue },
  { id: 'UNASSIGNED', label: 'Sin responsable', icon: 'person_off', match: r => isOpen(r) && !r.assignee },
  { id: 'HIGH', label: 'Prioridad 1 y 2', icon: 'priority_high', match: r => isOpen(r) && r.priority !== null && r.priority <= 2 },
  { id: 'DONE', label: 'Resueltos', icon: 'task_alt', match: r => !isOpen(r) },
  { id: 'ALL', label: 'Todos', icon: 'list', match: () => true },
];

@Component({
  selector: 'app-incidents',
  imports: [CommonModule, FormsModule, MatButtonModule, MatIconModule],
  templateUrl: './incidents.component.html',
  styleUrl: './incidents.component.scss',
})
export class IncidentsComponent implements OnInit {
  private http = inject(HttpClient);
  private base = `${API_BASE_URL}/production-incidents`;
  private membersApi = inject(MemberService);
  members = signal<Member[]>([]);

  readonly fields = FIELD_LABELS;
  incidents = signal<Incident[]>([]);
  quick = signal<Quick>('OPEN');
  status = signal<string[]>([]);
  priorityFilter = signal<string[]>([]);
  person = signal<string[]>([]);
  from = signal('');
  to = signal('');
  search = signal('');
  sort = signal<{ by: Sort; desc: boolean }>({ by: 'openedAt', desc: true });
  readonly columns: { by: Sort | null; label: string }[] = [
    { by: 'number', label: 'Incidente' }, { by: null, label: 'Resumen' }, { by: 'status', label: 'Estado' },
    { by: 'priority', label: 'Prioridad' }, { by: 'assignee', label: 'Responsable' },
    { by: 'openedAt', label: 'Apertura' }, { by: 'targetAt', label: 'Plazo' },
  ];
  error = signal('');
  success = signal('');
  busy = signal(false);

  selected = signal<string | null>(null);
  log = signal<Entry[]>([]);
  priority: number | null = null;
  comment = '';

  preview = signal<Preview | null>(null);
  /** Diferencias que se tomarán de la planilla, como "numero|campo". */
  take = new Set<string>();
  skip = new Set<string>();
  close = new Set<string>();

  statuses = computed(() => [...new Set([...Object.keys(STATUS_LABELS), ...this.incidents().map(i => i.row.status)])]);
  people = computed(() => [...new Set(this.incidents().map(i => i.row.assignee).filter(Boolean))].sort((a, b) => a.localeCompare(b, 'es')));
  priorities = computed(() => [...new Set(this.incidents().map(i => i.row.priority).filter((p): p is number => p !== null))].sort((a, b) => a - b));
  openCount = computed(() => this.incidents().filter(i => isOpen(i.row)).length);

  /** Todo lo filtrado salvo las tarjetas, para que sus números sigan a los demás filtros. */
  private filtered = computed(() => {
    const status = this.status(), priority = this.priorityFilter(), person = this.person();
    const from = this.from(), to = this.to(), text = this.search().trim().toLowerCase();
    return this.incidents().filter(({ row, lastComment }) => {
      const day = row.openedAt?.slice(0, 10) ?? '';
      return (!status.length || status.includes(row.status))
        && (!priority.length || priority.includes(String(row.priority)))
        && (!person.length || person.includes(row.assignee || '-'))
        && (!from || day >= from) && (!to || (!!day && day <= to))
        && (!text || `${row.number} ${row.summary} ${row.assignee} ${lastComment}`.toLowerCase().includes(text));
    });
  });
  cards = computed(() => QUICK.map(q => ({ ...q, total: this.filtered().filter(i => q.match(i.row)).length })));
  visible = computed(() => {
    const match = QUICK.find(q => q.id === this.quick())!.match;
    const { by, desc } = this.sort();
    return this.filtered().filter(i => match(i.row)).sort((a, b) => {
      const x = a.row[by], y = b.row[by];
      // Los vacíos van al final en cualquier sentido.
      if (x === null || x === '') return y === null || y === '' ? 0 : 1;
      if (y === null || y === '') return -1;
      return String(x).localeCompare(String(y), 'es', { numeric: true }) * (desc ? -1 : 1);
    });
  });
  filtering = computed(() => this.quick() !== 'OPEN'
    || !!(this.status().length || this.priorityFilter().length || this.person().length || this.from() || this.to() || this.search()));

  // Selección para acciones masivas. Lo seleccionado que deja de verse por un filtro se descarta al actuar.
  checked = signal<ReadonlySet<string>>(new Set());
  selectedRows = computed(() => this.visible().filter(i => this.checked().has(i.row.number)));
  selectedNumbers = computed(() => this.selectedRows().map(i => i.row.number));
  allChecked = computed(() => this.visible().length > 0 && this.selectedRows().length === this.visible().length);
  someChecked = computed(() => this.selectedRows().length > 0 && !this.allChecked());
  /** Números pendientes de confirmar para eliminar. */
  confirmDelete = signal<string[] | null>(null);
  bulkStatus = '';
  bulkPriority: number | null = null;
  bulkResponsible = '';
  bulkComment = '';

  pickCard(id: Quick) { this.status.set([]); this.quick.set(id); }
  /** Elegir estados muestra todos los que los tengan, estén abiertos o resueltos. */
  pickStatus(status: string[]) { this.status.set(status); this.quick.set(status.length ? 'ALL' : 'OPEN'); }
  /** Marca o desmarca un valor en un filtro de selección múltiple. */
  toggleIn(list: string[], value: string) { return list.includes(value) ? list.filter(v => v !== value) : [...list, value]; }
  summarize(list: string[], all: string, show: (v: string) => string = v => v) {
    return list.length === 0 ? all : list.length === 1 ? show(list[0]) : `${list.length} seleccionados`;
  }
  personLabel = (v: string) => v === '-' ? 'Sin responsable' : v;
  priorityLabel = (v: string) => v;

  isChecked(row: Row) { return this.checked().has(row.number); }
  check(row: Row) {
    this.checked.update(c => { const n = new Set(c); if (!n.delete(row.number)) n.add(row.number); return n; });
  }
  checkAll() {
    this.checked.set(this.allChecked() ? new Set() : new Set(this.visible().map(i => i.row.number)));
  }
  uncheckAll() { this.checked.set(new Set()); this.confirmDelete.set(null); }

  askDelete(numbers: string[]) { this.confirmDelete.set(numbers); }
  doDelete() {
    const numbers = this.confirmDelete();
    if (!numbers?.length) return;
    this.run(async () => {
      if (numbers.length === 1) await firstValueFrom(this.http.delete(`${this.base}/${encodeURIComponent(numbers[0])}`));
      else await firstValueFrom(this.http.post(`${this.base}/bulk-delete`, { numbers }));
      this.confirmDelete.set(null);
      this.checked.update(c => new Set([...c].filter(n => !numbers.includes(n))));
      if (this.selected() && numbers.includes(this.selected()!)) this.selected.set(null);
      await this.load();
      this.success.set(numbers.length === 1 ? `Incidente ${numbers[0]} eliminado.` : `${numbers.length} incidentes eliminados.`);
    });
  }

  /** Aplica a todos los marcados solo lo que se haya llenado en la barra. */
  bulkApply() {
    const numbers = this.selectedNumbers();
    const edit: Record<string, unknown> = {};
    if (this.bulkStatus) edit['status'] = this.bulkStatus;
    if (this.bulkPriority !== null) edit['priority'] = this.bulkPriority;
    if (this.bulkResponsible === 'none') edit['assignee'] = '';
    else if (this.bulkResponsible) edit['memberId'] = Number(this.bulkResponsible);
    if (this.bulkComment.trim()) edit['comment'] = this.bulkComment;
    if (!numbers.length || !Object.keys(edit).length) { this.error.set('Elige al menos un cambio para aplicar.'); return; }
    this.run(async () => {
      await firstValueFrom(this.http.post(`${this.base}/bulk-edit`, { numbers, edit }));
      this.bulkStatus = ''; this.bulkPriority = null; this.bulkResponsible = ''; this.bulkComment = '';
      this.checked.set(new Set());
      await this.load();
      this.success.set(`${numbers.length} incidente(s) actualizados.`);
    });
  }
  order(by: Sort) { this.sort.update(s => ({ by, desc: s.by === by ? !s.desc : by === 'openedAt' })); }
  clear() {
    this.quick.set('OPEN');
    for (const f of [this.status, this.priorityFilter, this.person]) f.set([]);
    for (const f of [this.from, this.to, this.search]) f.set('');
  }
  /** "vence en 2 d" o "vencido hace 5 h" para los abiertos con plazo. */
  remaining(row: Row) {
    if (!isOpen(row) || !row.targetAt) return '';
    const hours = (new Date(row.targetAt).getTime() - Date.now()) / 36e5;
    const size = Math.abs(hours) < 24 ? `${Math.max(1, Math.round(Math.abs(hours)))} h` : `${Math.round(Math.abs(hours) / 24)} d`;
    return hours < 0 ? `vencido hace ${size}` : `vence en ${size}`;
  }
  tone(status: string) {
    return ({ Open: 'open', 'Work In Progress': 'progress', Reopen: 'reopen', Restored: 'done', Closed: 'closed' } as Record<string, string>)[status] ?? 'closed';
  }

  ngOnInit() {
    this.load();
    this.membersApi.getAll().subscribe({
      next: members => this.members.set([...members].sort((a, b) => a.name.localeCompare(b.name, 'es'))),
      error: e => this.fail(e),
    });
  }

  /** value: id de la persona, '' para dejar sin responsable. */
  setResponsible(row: Row, value: string) {
    if (value === 'text') return;
    this.run(() => this.update(row.number, value ? { memberId: Number(value) } : { assignee: '' }));
  }

  label(status: string) { return STATUS_LABELS[status] ?? status; }
  overdue(row: Row) { return isOverdue(row); }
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
    this.priority = row.priority; this.comment = '';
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
    this.run(() => this.update(row.number, { priority: this.priority, comment: this.comment }));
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
