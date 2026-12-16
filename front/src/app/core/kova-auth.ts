import {isKovaInstancePath} from './instance-path';
import { DOCUMENT } from '@angular/common';
import { HttpBackend, HttpClient, HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of, switchMap, throwError } from 'rxjs';
import { API_BASE_URL } from '../config/api.config';

export interface KovaSession { organizationName: string; organizationId: string; role: string; status: string; }
@Injectable({ providedIn: 'root' })
export class KovaAuth {
  private readonly document = inject(DOCUMENT);
  private readonly http = inject(HttpClient);
  readonly pilot = isKovaInstancePath(new URL(this.document.baseURI).pathname);
  readonly account = signal<KovaSession | null>(null);
  /** Instalación local: único propietario, siempre administra. En KOVA depende del rol del permiso (OWNER/ADMIN). */
  readonly isAdmin = computed(() => !this.pilot || ['OWNER', 'ADMIN'].includes(this.account()?.role ?? ''));
  private readonly base = new URL('./', this.document.baseURI);
  endpoint(path: string) { return new URL(path, this.base).toString(); }
  session() {
    return this.http.get<KovaSession>(this.endpoint('auth/session')).pipe(
      map(value => { this.account.set(value); return value; }),
    );
  }
  login() { this.document.location.assign(this.endpoint('oauth2/authorization/kova')); }
  logout() {
    return this.http.get<{headerName: string; token: string}>(this.endpoint('auth/csrf')).pipe(
      switchMap(csrf => this.http.post(this.endpoint('auth/logout'), null, {
        headers: { [csrf.headerName]: csrf.token },
      })),
      map(() => { this.account.set(null); }),
    );
  }
}

/**
 * 401 o 403 de acceso (permiso revocado, otra organización) cierran la sesión. Un 403 marcado como rechazo
 * por rol solo impide esa acción: la persona sigue dentro y ve el mensaje del servidor.
 */
export function endsKovaSession(status: number, denied: string | null | undefined): boolean {
  if (status === 401) return true;
  return status === 403 && denied !== 'role';
}

export const kovaGuard: CanActivateFn = () => {
  const auth = inject(KovaAuth);
  const router = inject(Router);
  if (!auth.pilot) return true;
  return auth.session().pipe(map(() => true), catchError(() => of(router.createUrlTree(['/acceso']))));
};

export const kovaInterceptor: HttpInterceptorFn = (request, next) => {
  const auth = inject(KovaAuth);
  const router = inject(Router);
  const raw = new HttpClient(inject(HttpBackend));
  const api = API_BASE_URL.replace(/\/$/, '');
  if (!auth.pilot || !(request.url === api || request.url.startsWith(api + '/'))) return next(request);
  const submit = ['GET', 'HEAD', 'OPTIONS'].includes(request.method)
    ? next(request)
    : raw.get<{headerName: string; token: string}>(auth.endpoint('auth/csrf')).pipe(
        switchMap(csrf => next(request.clone({ setHeaders: { [csrf.headerName]: csrf.token } }))),
      );
  return submit.pipe(catchError((error: HttpErrorResponse) => {
    if (endsKovaSession(error.status, error.headers?.get('X-TaskTracker-Denied'))) {
      auth.account.set(null);
      void router.navigate(['/acceso'], { queryParams: { estado: 'denegado' } });
    }
    return throwError(() => error);
  }));
};
