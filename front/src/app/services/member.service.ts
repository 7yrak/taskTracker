import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Member, MemberRequest, MemberUsage } from '../models/member.model';
import { API_BASE_URL } from '../config/api.config';

@Injectable({ providedIn: 'root' })
export class MemberService {
  private http = inject(HttpClient);
  private base = `${API_BASE_URL}/members`;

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
