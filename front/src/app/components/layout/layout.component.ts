import { CatalogService } from '../../services/catalog.service';
import { Component, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Auth } from '../../core/auth';
import { Router, RouterOutlet, RouterLink, RouterLinkActive } from '@angular/router';
import { MatToolbarModule } from '@angular/material/toolbar';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatMenuModule } from '@angular/material/menu';
import { MatTooltipModule } from '@angular/material/tooltip';
import { KovaAuth } from '../../core/kova-auth';
import { ThemeService } from '../../services/theme.service';
import { LogoComponent } from '../shared/logo/logo.component';

@Component({
  selector: 'app-layout',
  imports: [
    RouterOutlet, RouterLink, RouterLinkActive,
    MatToolbarModule,
    MatIconModule, MatButtonModule, MatMenuModule, MatTooltipModule,
    LogoComponent
  ],
  templateUrl: './layout.component.html',
  styleUrl: './layout.component.scss'
})
export class LayoutComponent {
  theme = inject(ThemeService);
  readonly auth = inject(Auth);
  readonly kova = inject(KovaAuth);
  readonly catalogs = inject(CatalogService);
  private router = inject(Router);

  get initial(): string {
    return (this.auth.account()?.username ?? '?').charAt(0).toUpperCase();
  }

  logout() {
    const done: Observable<unknown> = this.kova.pilot ? this.kova.logout() : this.auth.logout();
    done.subscribe({ next: () => void this.router.navigateByUrl('/acceso') });
  }

  navItems = [
    { label: 'Dashboard',     icon: 'dashboard',     route: '/dashboard' },
    { label: 'Proyectos',     icon: 'folder',        route: '/projects' },
    { label: 'Tareas',        icon: 'task_alt',      route: '/tasks' },
    ...(!this.kova.pilot ? [{ label: 'Capacidad', icon: 'date_range', route: '/capacity' }] : []),
    ...(!this.kova.pilot ? [{ label: 'Incidentes', icon: 'report_problem', route: '/incidentes' }] : []),
    { label: 'Horas extras', icon: 'more_time', route: '/overtime' },
    { label: 'Equipo',        icon: 'group',         route: '/team' },
    { label: 'Recordatorios', icon: 'notifications', route: '/reminders' }
  ];

  constructor() {
    if (this.kova.pilot) this.catalogs.ready.set(true);
    else void this.catalogs.load();
    void this.theme.load();
  }

  isTasksRoute(): boolean {
    return this.router.url.includes('/tasks');
  }
  isOvertimeRoute(): boolean {
    return this.router.url.split('?')[0] === '/overtime';
  }
}
