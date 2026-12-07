import { ChangeDetectorRef, Component, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { MatButtonModule } from '@angular/material/button';
import { MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { ImportResult, ImportRow, TaskService } from '../../../services/task.service';

/** Carga masiva: descargar plantilla, subirla, revisar y recién entonces crear. */
@Component({
  selector: 'app-task-import-dialog',
  imports: [DatePipe, MatButtonModule, MatDialogModule, MatIconModule],
  templateUrl: './task-import-dialog.component.html',
  styleUrl: './task-import-dialog.component.scss',
})
export class TaskImportDialogComponent {
  private api = inject(TaskService);
  private change = inject(ChangeDetectorRef);
  private ref = inject<MatDialogRef<TaskImportDialogComponent, boolean>>(MatDialogRef);
  private file: File | null = null;
  fileName = '';
  rows: ImportRow[] = [];
  chosen = new Set<number>();
  result: ImportResult | null = null;
  busy = false;
  error = '';

  get invalid() {
    return this.rows.filter((r) => r.errors.length).length;
  }

  async download() {
    this.error = '';
    try {
      const blob = await firstValueFrom(this.api.downloadTemplate());
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'plantilla-tareas.xlsx';
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch {
      this.error = 'No se pudo descargar la plantilla.';
    }
    this.change.markForCheck();
  }

  async load(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;
    this.file = file;
    this.fileName = file.name;
    this.rows = [];
    this.chosen.clear();
    await this.run(async () => {
      this.rows = await firstValueFrom(this.api.previewImport(file));
      // Las repetidas quedan sin marcar: decide la persona.
      this.chosen = new Set(this.rows.filter((r) => !r.errors.length && !r.duplicate).map((r) => r.line));
    });
  }

  toggle(line: number) {
    if (!this.chosen.delete(line)) this.chosen.add(line);
  }

  async create() {
    if (!this.file || !this.chosen.size || this.busy) return;
    await this.run(async () => {
      this.result = await firstValueFrom(this.api.applyImport(this.file!, [...this.chosen]));
    });
  }

  close() {
    this.ref.close(!!this.result?.imported);
  }

  private async run(action: () => Promise<void>) {
    this.busy = true;
    this.error = '';
    this.ref.disableClose = true;
    try {
      await action();
    } catch (e: any) {
      this.error = e.error?.message || 'No se pudo procesar el archivo.';
    } finally {
      this.busy = false;
      // Con tareas creadas solo se cierra con el botón, para que la lista se actualice.
      this.ref.disableClose = !!this.result;
      this.change.markForCheck();
    }
  }
}
