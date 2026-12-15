import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import { Member, MemberUsage } from '../../../models/member.model';

export interface MemberOffboardData {
  member: Member;
  usage: MemberUsage;
  others: Member[];
  /** Se llegó aquí al intentar eliminar a alguien con historial. */
  fromDelete: boolean;
}

@Component({
  selector: 'app-member-offboard-dialog',
  imports: [FormsModule, MatDialogModule, MatButtonModule, MatCheckboxModule, MatFormFieldModule, MatSelectModule],
  template: `
    <h2 mat-dialog-title>Dar de baja a {{ data.member.name }}</h2>
    <mat-dialog-content>
      @if (data.fromDelete) {
        <p class="note">No se puede eliminar porque tiene historial. Puedes darle de baja y ese historial se conserva.</p>
      }
      <p>Ya no aparecerá para asignarle trabajo. Se conservan sus tareas completadas, horas, ausencias y proyectos, y puedes reactivar a esta persona cuando quieras.</p>

      @if (data.usage.pendingTasks.length) {
        <h3>Tareas sin completar: {{ data.usage.pendingTasks.length }}</h3>
        <ul>
          @for (t of data.usage.pendingTasks; track t.id) {
            <li>{{ t.title }} <small>{{ t.project }}</small></li>
          }
        </ul>
        <mat-form-field appearance="outline" subscriptSizing="dynamic">
          <mat-label>Pasar estas tareas a</mat-label>
          <mat-select [(ngModel)]="reassignTo">
            <mat-option [value]="0">Nadie (quedan sin esta persona)</mat-option>
            @for (m of data.others; track m.id) {
              <mat-option [value]="m.id">{{ m.name }}</mat-option>
            }
          </mat-select>
        </mat-form-field>
      }

      @if (data.usage.futureAssignments) {
        <mat-checkbox [(ngModel)]="endAssignments">Terminar desde hoy sus asignaciones en Capacidad</mat-checkbox>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancelar</button>
      <button mat-flat-button color="primary" [mat-dialog-close]="{ reassignTo: reassignTo || null, endAssignments }">Dar de baja</button>
    </mat-dialog-actions>
  `,
  styles: [`
    h3 { margin: 16px 0 8px; font-size: 14px; }
    ul { margin: 0 0 16px; padding-left: 18px; max-height: 180px; overflow: auto; }
    li small { color: var(--text-secondary); margin-left: 6px; }
    mat-form-field { width: 100%; margin-bottom: 8px; }
    .note { background: var(--blue-soft); border-left: 4px solid var(--blue); border-radius: var(--radius-sm); padding: 8px 12px; }
  `]
})
export class MemberOffboardDialogComponent {
  readonly data = inject<MemberOffboardData>(MAT_DIALOG_DATA);
  reassignTo = 0;
  endAssignments = true;
}
