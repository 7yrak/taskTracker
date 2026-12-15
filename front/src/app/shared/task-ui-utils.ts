import { TaskStatus, TaskPriority, STATUS_LABELS, PRIORITY_LABELS } from '../models/task.model';
import { ProjectStatus } from '../models/project.model';

export const TASK_STATUSES: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE', 'BLOCKED', 'STOPPED'];
export const TASK_PRIORITIES: TaskPriority[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];

export const PROJECT_STATUSES: ProjectStatus[] = [
  ProjectStatus.INITIATED,
  ProjectStatus.PLANNING,
  ProjectStatus.IN_PROGRESS,
  ProjectStatus.ON_HOLD,
  ProjectStatus.MONITORING,
  ProjectStatus.COMPLETED,
  ProjectStatus.CLOSED
];

export const PROJECT_STATUS_LABELS: Record<ProjectStatus, string> = {
  [ProjectStatus.INITIATED]: 'Iniciado',
  [ProjectStatus.PLANNING]: 'Planificación',
  [ProjectStatus.IN_PROGRESS]: 'En Ejecución',
  [ProjectStatus.ON_HOLD]: 'Detenido',
  [ProjectStatus.MONITORING]: 'Seguimiento y Control',
  [ProjectStatus.COMPLETED]: 'Finalizado',
  [ProjectStatus.CLOSED]: 'Cerrado'
};

export const PROJECT_STATUS_COLORS: Record<ProjectStatus, string> = {
  [ProjectStatus.INITIATED]: 'var(--gray-text)',
  [ProjectStatus.PLANNING]: 'var(--blue)',
  [ProjectStatus.IN_PROGRESS]: 'var(--accent)',
  [ProjectStatus.ON_HOLD]: 'var(--red)',
  [ProjectStatus.MONITORING]: 'var(--purple)',
  [ProjectStatus.COMPLETED]: 'var(--green-text)',
  [ProjectStatus.CLOSED]: 'var(--text-secondary)'
};

export { STATUS_LABELS, PRIORITY_LABELS };

export function parseIsoDateLike(value?: string | null): Date | null {
  if (!value) return null;
  const normalized = value.includes('T') ? value : `${value}T00:00:00`;
  const date = new Date(normalized);
  return Number.isNaN(date.getTime()) ? null : date;
}

export function formatDateYmd(date: Date): string {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

/** Los proyectos cerrados no se ofrecen en selectores; se conserva el que un registro ya tiene elegido. */
export function openProjects<T extends { id: number; status?: string }>(projects: readonly T[], keep?: number | string | null): T[] {
  return projects.filter(p => p.status !== 'CLOSED' || String(p.id) === String(keep ?? ''));
}
