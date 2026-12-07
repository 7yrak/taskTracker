import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Task, TaskCommentRequest, TaskRequest } from '../models/task.model';
import { API_BASE_URL } from '../config/api.config';

export interface ImportRow {
  line: number;
  project: string;
  title: string;
  parent: string;
  assignees: string[];
  startDate: string | null;
  dueDate: string | null;
  priority: string;
  status: string;
  duplicate: boolean;
  errors: string[];
  warnings: string[];
}

export interface ImportResult {
  imported: number;
  skipped: number;
  warnings: string[];
}

@Injectable({ providedIn: 'root' })
export class TaskService {
  bulkUpdate(request: import('../models/task.model').TaskBulkUpdateRequest): Observable<Task[]> {
    return this.http.patch<Task[]>(`${this.base}/bulk`, request);
  }
  private http = inject(HttpClient);
  private base = `${API_BASE_URL}/tasks`;

  getAll(filters?: { projectIds?: number[]; statuses?: string[]; priorities?: string[]; assigneeIds?: number[] }): Observable<Task[]> {
    let params = new HttpParams().set('_t', Date.now().toString());
    filters?.projectIds?.forEach(id => params = params.append('projectId', String(id)));
    filters?.statuses?.forEach(s  => params = params.append('status', s));
    filters?.priorities?.forEach(p => params = params.append('priority', p));
    filters?.assigneeIds?.forEach(id => params = params.append('assigneeId', String(id)));
    return this.http.get<Task[]>(this.base, { params });
  }

  moveHierarchy(id: number, parentId: number | null, projectId: number | null): Observable<void> {
    return this.http.patch<void>(`${this.base}/${id}/hierarchy`, { parentId, projectId });
  }

  getById(id: number): Observable<Task> {
    return this.http.get<Task>(`${this.base}/${id}`);
  }

  create(req: TaskRequest): Observable<Task> {
    return this.http.post<Task>(this.base, req);
  }

  update(id: number, req: TaskRequest): Observable<Task> {
    return this.http.put<Task>(`${this.base}/${id}`, req);
  }

  updateStatus(id: number, status: string): Observable<Task> {
    return this.http.patch<Task>(`${this.base}/${id}/status`, { status });
  }

  addComment(id: number, comment: TaskCommentRequest): Observable<Task> {
    return this.http.post<Task>(`${this.base}/${id}/comments`, comment);
  }

  updateComment(taskId: number, commentId: number, comment: TaskCommentRequest): Observable<Task> {
    return this.http.put<Task>(`${this.base}/${taskId}/comments/${commentId}`, comment);
  }

  deleteComment(taskId: number, commentId: number): Observable<Task> {
    return this.http.delete<Task>(`${this.base}/${taskId}/comments/${commentId}`);
  }

  delete(id: number): Observable<void> {
    return this.http.delete<void>(`${this.base}/${id}`);
  }

  deleteAll(): Observable<void> {
    return this.http.delete<void>(this.base);
  }

  bulkDelete(ids: number[]): Observable<{ deleted: number }> {
    return this.http.post<{ deleted: number }>(`${this.base}/bulk-delete`, ids);
  }

  previewImport(file: File): Observable<ImportRow[]> {
    const form = new FormData();
    form.append('file', file);
    return this.http.post<ImportRow[]>(`${this.base}/import/preview`, form);
  }

  applyImport(file: File, lines: number[]): Observable<ImportResult> {
    const form = new FormData();
    form.append('file', file);
    form.append('lines', lines.join(','));
    return this.http.post<ImportResult>(`${this.base}/import/apply`, form);
  }

  downloadTemplate(): Observable<Blob> {
    return this.http.get(`${this.base}/import/template`, { responseType: 'blob' });
  }

  exportView(rows: { id: number; level: number }[]): Observable<Blob> {
    return this.http.post(`${this.base}/export/view`, rows, { responseType: 'blob' });
  }
}
