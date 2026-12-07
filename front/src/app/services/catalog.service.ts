import { HttpClient } from '@angular/common/http';
import { inject, Injectable, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../config/api.config';
import { INCIDENT_STATUS_LABELS, IncidentStatus } from '../models/incident.model';
import { PRIORITY_LABELS, STATUS_LABELS } from '../models/task.model';
import { PROJECT_STATUSES, PROJECT_STATUS_COLORS, PROJECT_STATUS_LABELS, TASK_PRIORITIES, TASK_STATUSES } from '../shared/task-ui-utils';

export interface CatalogOption { catalog: string; code: string; label: string; color: string; letter: string; sortOrder: number; active: boolean; builtin?: boolean }

// Listas compartidas por las pantallas. Parten con los valores de fábrica y se reemplazan por los del mantenedor.
export const INCIDENT_STATUSES = Object.keys(INCIDENT_STATUS_LABELS) as IncidentStatus[];
export const ENVIRONMENTS: string[] = ['DESA', 'CERT', 'UAT', 'PROD'];
export const ENVIRONMENT_LABELS: Record<string, string> = { DESA: 'DESA', CERT: 'CERT', UAT: 'UAT', PROD: 'PROD' };
export const REMINDER_STATUSES: string[] = ['PENDING', 'IN_PROGRESS', 'COMPLETED', 'OVERDUE'];
export const REMINDER_STATUS_LABELS: Record<string, string> = { PENDING: 'Pendiente', IN_PROGRESS: 'En Progreso', COMPLETED: 'Completado', OVERDUE: 'Vencido' };
export const EVIDENCE_TYPES: string[] = ['INCIDENT', 'CORRECTION'];
export const EVIDENCE_LABELS: Record<string, string> = { INCIDENT: 'Del incidente', CORRECTION: 'De la corrección' };
export const ROLES: string[] = [];
export const ABSENCE_TYPES: CatalogOption[] = ([
  ['VACACIONES', 'Vacaciones', '#FACC15', 'V'], ['LICENCIA', 'Licencia médica', '#F87171', 'L'],
  ['ADMINISTRATIVO', 'Día administrativo', '#2DD4BF', 'A'], ['PERMISO', 'Permiso o salida', '#F9A8D4', 'P'],
  ['OTRA', 'Otra ausencia', '#94A3B8', 'O'],
] as const).map(([code, label, color, letter], sortOrder) => ({ catalog: 'ABSENCE_TYPE', code, label, color, letter, sortOrder, active: true }));

@Injectable({ providedIn: 'root' })
export class CatalogService {
  private readonly http = inject(HttpClient);
  readonly url = `${API_BASE_URL}/catalogs`;
  readonly options = signal<CatalogOption[]>([]);
  readonly ready = signal(false);

  async load(): Promise<void> {
    try {
      const options = await firstValueFrom(this.http.get<CatalogOption[]>(this.url));
      this.options.set(options);
      this.apply(options);
    } catch {
      // Sin mantenedores (instancias KOVA o servidor anterior) se usan los valores de fábrica.
    } finally {
      this.ready.set(true);
    }
  }

  // Se actualizan los mismos objetos que ya usan las pantallas, así el cambio llega a todas.
  private apply(options: CatalogOption[]) {
    const lists: [string, Record<string, string> | null, string[]][] = [
      ['PROJECT_STATUS', PROJECT_STATUS_LABELS, PROJECT_STATUSES], ['TASK_STATUS', STATUS_LABELS, TASK_STATUSES],
      ['PRIORITY', PRIORITY_LABELS, TASK_PRIORITIES], ['INCIDENT_STATUS', INCIDENT_STATUS_LABELS, INCIDENT_STATUSES],
      ['ENVIRONMENT', ENVIRONMENT_LABELS, ENVIRONMENTS], ['REMINDER_STATUS', REMINDER_STATUS_LABELS, REMINDER_STATUSES],
      ['EVIDENCE_TYPE', EVIDENCE_LABELS, EVIDENCE_TYPES], ['ROLE', null, ROLES],
    ];
    for (const [catalog, labels, codes] of lists) {
      const own = options.filter(o => o.catalog === catalog);
      if (!own.length) continue;
      if (labels) for (const o of own) labels[o.code] = o.label;
      codes.splice(0, codes.length, ...own.filter(o => o.active).map(o => o.code));
    }
    for (const o of options) {
      if (o.catalog === 'PROJECT_STATUS' && o.color) (PROJECT_STATUS_COLORS as Record<string, string>)[o.code] = o.color;
    }
    const absences = options.filter(o => o.catalog === 'ABSENCE_TYPE');
    if (absences.length) ABSENCE_TYPES.splice(0, ABSENCE_TYPES.length, ...absences);
  }
}
