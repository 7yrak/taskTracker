import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { KovaAuth } from '../core/kova-auth';

@Component({
  standalone: true,
  selector: 'app-kova-login',
  template: `
    <main class="access">
      <section>
        <p class="eyebrow">TASKTRACKER · KOVA</p>
        <h1>Tu trabajo, conectado.</h1>
        <p>Ingresa con tu cuenta KOVA para acceder al espacio de tu organización.</p>
        @if (denied) {
          <p role="alert">No se pudo autorizar el acceso. Comprueba que tu organización tenga la prueba habilitada en KOVA.</p>
        }
        @if (error()) { <p role="alert">{{ error() }}</p> }
        <button type="button" (click)="login()">Ingresar con KOVA</button>
        <a href="/kova/portal">Volver a Mis productos</a>
        <small>Esta instancia de prueba tiene datos independientes de la instalación habitual.</small>
      </section>
    </main>
  `,
  styles: [`
    .access{min-height:100vh;display:grid;place-items:center;padding:24px;background:var(--bg-app);color:var(--text-primary)}
    section{max-width:510px;background:var(--bg-card);padding:40px;border-radius:var(--radius-md);border:var(--border-width) solid var(--border)}
    .eyebrow{color:var(--accent-text);letter-spacing:.18em;font-size:12px}h1{font-size:36px;line-height:1.1}
    p{line-height:1.6}button{background:var(--accent);color:var(--on-accent);border:0;border-radius:8px;padding:15px 22px;font:inherit;cursor:pointer}
    a,small{display:block;margin-top:22px}a{color:var(--accent)}small{color:var(--text-secondary)}
    [role=alert]{background:var(--red-soft);padding:14px;border-radius:8px;color:var(--red-text)}
  `],
})
export class KovaLogin {
  readonly auth = inject(KovaAuth);
  readonly denied = inject(ActivatedRoute).snapshot.queryParamMap.get('estado') === 'denegado';
  readonly error = signal('');
  login() { this.auth.login(); }
}
