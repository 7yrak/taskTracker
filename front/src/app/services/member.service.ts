import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Member, MemberRequest, MemberUsage } from '../models/member.model';
import { API_BASE_URL } from '../config/api.config';

export interface TeamImportRow { line: number; name: string; email: string; role: string; status: 'NEW' | 'EXISTS' | 'INACTIVE_EXISTS' | 'ERROR'; errors: string[]; warnings: string[] }
export interface TeamImportPreview { rows: TeamImportRow[]; toCreate: number; existing: number; withErrors: number; maxRows: number }
export interface TeamImportResult { created: number; skippedExisting: number; skippedInvalid: number; addedToRoster: number; warnings: string[] }

@Injectable({ providedIn: 'root' })
export class MemberService {
  private http = inject(HttpClient);
  private base = `${API_BASE_URL}/members`;

  importTemplate(): Observable<Blob> {
    return this.http.get(`${this.base}/import/template`, { responseType: 'blob' });
  }

  importPreview(file: File): Observable<TeamImportPreview> {
    const form = new FormData();
    form.append('file', file);
    return this.http.post<TeamImportPreview>(`${this.base}/import/preview`, form);
  }

  importApply(file: File, skipInvalid: boolean, addToRoster: boolean): Observable<TeamImportResult> {
    const form = new FormData();
    form.append('file', file);
    form.append('skipInvalid', String(skipInvalid));
    form.append('addToRoster', String(addToRoster));
    return this.http.post<TeamImportResult>(`${this.base}/import/apply`, form);
  }

  getAll(): Observable<Member[]> {
    return this.http.get<Member[]>(this.base);
  }

  create(req: MemberRequest): Observable<Member> {
    return this.http.post<Member>(this.base, req);
  }

  update(id: number, req: MemberRequest): Observable<Member> {
    return this.http.put<Member>(`${this.base}/${id}`, req);
  }

  usage(id: number): Observable<MemberUsage> {
    return this.http.get<MemberUsage>(`${this.base}/${id}/usage`);
  }

  deactivate(id: number, reassignTo: number | null, endAssignments: boolean): Observable<Member> {
    return this.http.post<Member>(`${this.base}/${id}/deactivate`, { reassignTo, endAssignments });
  }

  reactivate(id: number): Observable<Member> {
    return this.http.post<Member>(`${this.base}/${id}/reactivate`, {});
  }

  delete(id: number): Observable<void> {
    return this.http.delete<void>(`${this.base}/${id}`);
  }
}
