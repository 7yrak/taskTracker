import { Component, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Subject } from 'rxjs';
import { startWith, switchMap } from 'rxjs/operators';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatDialogModule, MatDialog } from '@angular/material/dialog';
import { MatChipsModule } from '@angular/material/chips';
import { MatTableModule } from '@angular/material/table';
import { MatSortModule, Sort } from '@angular/material/sort';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MemberService } from '../../services/member.service';
import { Member, MemberUsage } from '../../models/member.model';
import { KovaAuth } from '../../core/kova-auth';
import { TeamImportDialogComponent } from '../shared/team-import-dialog/team-import-dialog.component';
import { MemberDialogComponent } from '../shared/member-dialog/member-dialog.component';
import { ConfirmDialogComponent } from '../shared/confirm-dialog/confirm-dialog.component';
import { MemberOffboardDialogComponent } from '../shared/member-offboard-dialog/member-offboard-dialog.component';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';

const ROLE_STYLES: Record<string, { bg: string; fg: string; border: string }> = {
  'LIDER': { bg: 'var(--blue-soft)', fg: 'var(--blue-text)', border: 'var(--blue-border)' },
  'LEAD': { bg: 'var(--blue-soft)', fg: 'var(--blue-text)', border: 'var(--blue-border)' },
  'PM': { bg: 'var(--purple-soft)', fg: 'var(--purple-text)', border: 'var(--purple-border)' },
  'PROJECT MANAGER': { bg: 'var(--purple-soft)', fg: 'var(--purple-text)', border: 'var(--purple-border)' },
  'DESARROLLADOR': { bg: 'var(--green-soft)', fg: 'var(--green-text)', border: 'var(--green-border)' },
  'DEV': { bg: 'var(--green-soft)', fg: 'var(--green-text)', border: 'var(--green-border)' },
  'QA': { bg: 'var(--amber-soft)', fg: 'var(--amber-text)', border: 'var(--amber-border)' },
  'ANALISTA': { bg: 'var(--accent-dim)', fg: 'var(--accent-text)', border: 'var(--accent)' },
  'DISEÑO': { bg: 'var(--pink-soft)', fg: 'var(--pink-text)', border: 'var(--pink-border)' },
  'UX': { bg: 'var(--pink-soft)', fg: 'var(--pink-text)', border: 'var(--pink-border)' },
  'OPS': { bg: 'var(--gray-soft)', fg: 'var(--gray-text)', border: 'var(--gray-border)' }
};

const ROLE_PALETTE = [
  { bg: 'var(--accent-dim)', fg: 'var(--accent-text)', border: 'var(--accent)' },
  { bg: 'var(--green-soft)', fg: 'var(--green-text)', border: 'var(--green-border)' },
  { bg: 'var(--amber-soft)', fg: 'var(--amber-text)', border: 'var(--amber-border)' },
  { bg: 'var(--pink-soft)', fg: 'var(--pink-text)', border: 'var(--pink-border)' },
  { bg: 'var(--purple-soft)', fg: 'var(--purple-text)', border: 'var(--purple-border)' },
  { bg: 'var(--gray-soft)', fg: 'var(--gray-text)', border: 'var(--gray-border)' }
];

@Component({
  selector: 'app-team',
  imports: [
    CommonModule, FormsModule,
    MatCardModule, MatButtonModule, MatIconModule,
    MatDialogModule, MatChipsModule, MatSnackBarModule, MatTooltipModule,
    MatTableModule, MatSortModule, MatPaginatorModule, MatFormFieldModule, MatInputModule, MatSlideToggleModule
  ],
  templateUrl: './team.component.html',
  styleUrl: './team.component.scss'
})
export class TeamComponent {
  private memberService = inject(MemberService);
  private dialog = inject(MatDialog);
  private snack = inject(MatSnackBar);
  readonly auth = inject(KovaAuth);

  private refresh$ = new Subject<void>();
  searchTerm = signal('');
  pageIndex = signal(0);
  pageSize = signal(8);
  sortState = signal<Sort>({ active: 'member', direction: 'asc' });
  pageSizeOptions = [5, 8, 12, 20];

  members = toSignal(
    this.refresh$.pipe(
      startWith(undefined),
      switchMap(() => this.memberService.getAll())
    ),
    { initialValue: [] as Member[] }
  );

  showInactive = signal(false);
  activeCount = computed(() => this.members().filter(m => m.active).length);
  inactiveCount = computed(() => this.members().length - this.activeCount());

  filteredMembers = computed(() => {
    const query = this.searchTerm().trim().toLowerCase();
    const list = this.members().filter(m => m.active || this.showInactive());
    if (!query) return list;
    return list.filter(member => {
      const haystack = [
        member.name,
        member.email,
        member.role ?? '',
        ...(member.projectNames ?? [])
      ].join(' ').toLowerCase();
      return haystack.includes(query);
    });
  });

  sortedMembers = computed(() => {
    const list = [...this.filteredMembers()];
    const { active, direction } = this.sortState();
    if (!direction) return list;

    const multiplier = direction === 'asc' ? 1 : -1;
    return list.sort((a, b) => this.compareSortValues(
      this.sortValue(a, active),
      this.sortValue(b, active)
    ) * multiplier);
  });

  pagedMembers = computed(() => {
    const start = this.pageIndex() * this.pageSize();
    return this.sortedMembers().slice(start, start + this.pageSize());
  });

  displayedColumns = ['member', 'role', 'projects', 'tasks', 'actions'];

  openImport() {
    this.dialog.open(TeamImportDialogComponent, { width: '900px', maxWidth: '96vw', data: { roster: false } })
      .afterClosed().subscribe(changed => { if (changed) this.refresh$.next(); });
  }

  openCreate() {
    this.dialog.open(MemberDialogComponent, { width: '440px', data: null })
      .afterClosed().subscribe(result => {
        if (result) {
          this.memberService.create(result).subscribe({
            next: () => { this.refresh$.next(); this.snack.open('Miembro agregado', 'OK', { duration: 2500 }); },
            error: (e) => this.snack.open(e.error?.message || 'Error', 'OK', { duration: 3000 })
          });
        }
      });
  }

  openEdit(member: Member) {
    this.dialog.open(MemberDialogComponent, { width: '440px', data: member })
      .afterClosed().subscribe(result => {
        if (result) {
          this.memberService.update(member.id, result).subscribe({
            next: () => { this.refresh$.next(); this.snack.open('Miembro actualizado', 'OK', { duration: 2500 }); },
            error: (e) => this.snack.open(e.error?.message || 'Error', 'OK', { duration: 3000 })
          });
        }
      });
  }

  toggleInactive(show: boolean) {
    this.showInactive.set(show);
    this.pageIndex.set(0);
  }

  offboard(member: Member, fromDelete = false) {
    this.memberService.usage(member.id).subscribe({
      next: usage => this.openOffboard(member, usage, fromDelete),
      error: e => this.fail(e)
    });
  }

  reactivate(member: Member) {
    this.memberService.reactivate(member.id).subscribe({
      next: () => this.done(`${member.name} vuelve a estar en el equipo`),
      error: e => this.fail(e)
    });
  }

  confirmDelete(member: Member) {
    this.memberService.usage(member.id).subscribe({
      next: usage => {
        if (!usage.deletable) {
          if (member.active) this.openOffboard(member, usage, true);
          else this.snack.open('No se puede eliminar: tiene historial y ya está de baja.', 'OK', { duration: 5000 });
          return;
        }
        this.dialog.open(ConfirmDialogComponent, {
          data: { message: `¿Eliminar a "${member.name}" del equipo? No tiene historial y no se puede deshacer.` }
        }).afterClosed().subscribe(confirmed => {
          if (confirmed) {
            this.memberService.delete(member.id).subscribe({
              next: () => this.done('Miembro eliminado'),
              error: e => this.fail(e)
            });
          }
        });
      },
      error: e => this.fail(e)
    });
  }

  private openOffboard(member: Member, usage: MemberUsage, fromDelete: boolean) {
    const others = this.members().filter(m => m.active && m.id !== member.id)
      .sort((a, b) => a.name.localeCompare(b.name, 'es'));
    this.dialog.open(MemberOffboardDialogComponent, {
      width: '520px', maxWidth: '96vw', data: { member, usage, others, fromDelete }
    }).afterClosed().subscribe(choice => {
      if (!choice) return;
      this.memberService.deactivate(member.id, choice.reassignTo, choice.endAssignments).subscribe({
        next: () => this.done(`${member.name} quedó de baja`),
        error: e => this.fail(e)
      });
    });
  }

  private done(message: string) {
    this.refresh$.next();
    this.snack.open(message, 'OK', { duration: 2500 });
  }

  private fail(e: { error?: { message?: string } }) {
    this.snack.open(e.error?.message || 'No se pudo completar la acción', 'OK', { duration: 5000 });
  }

  getInitials(name: string): string {
    return name.split(' ').map(w => w[0]).join('').toUpperCase().slice(0, 2);
  }

  setSearchTerm(value: string) {
    this.searchTerm.set(value);
    this.pageIndex.set(0);
  }

  onSortChange(sort: Sort) {
    this.sortState.set(sort);
    this.pageIndex.set(0);
  }

  onPageChange(event: PageEvent) {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
  }

  private sortValue(member: Member, active: string): string | number {
    switch (active) {
      case 'member':
        return member.name ?? '';
      case 'role':
        return member.role ?? '';
      case 'projects':
        return member.projectNames?.length ?? 0;
      case 'tasks':
        return member.taskCount ?? 0;
      default:
        return member.name ?? '';
    }
  }

  private compareSortValues(a: string | number, b: string | number): number {
    if (typeof a === 'number' && typeof b === 'number') return a - b;
    return String(a).localeCompare(String(b), 'es', { sensitivity: 'base', numeric: true });
  }

  roleTone(role?: string): { bg: string; fg: string; border: string } {
    const normalized = (role ?? 'SIN ROL').trim().toUpperCase();
    if (ROLE_STYLES[normalized]) {
      return ROLE_STYLES[normalized];
    }
    const index = Array.from(normalized).reduce((acc, char) => acc + char.charCodeAt(0), 0) % ROLE_PALETTE.length;
    return ROLE_PALETTE[index];
  }

  clearSearch() {
    this.setSearchTerm('');
  }
}
