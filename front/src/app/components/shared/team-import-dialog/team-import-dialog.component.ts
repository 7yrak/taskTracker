import { ChangeDetectorRef, Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { MemberService, TeamImportPreview, TeamImportResult } from '../../../services/member.service';

export interface TeamImportData { /** Ofrece (y marca) agregar a las personas al planificador de Disponibilidad. */ roster: boolean }

const STATUS: Record<string, string> = {
  NEW: 'Se creará', EXISTS: 'Ya existe: se omite', INACTIVE_EXISTS: 'Dada de baja: se omite', ERROR: 'Con errores',
};

/** Carga del equipo desde Excel: plantilla, revisión por fila y recién entonces creación. Solo OWNER/ADMIN. */
@Component({
  selector: 'app-team-import-dialog',
  imports: [MatButtonModule, MatDialogModule, MatIconModule],
  templateUrl: './team-import-dialog.component.html',
  styleUrl: './team-import-dialog.component.scss',
})
export class TeamImportDialogComponent {
  private readonly members = inject(MemberService);
  private readonly change = inject(ChangeDetectorRef);
  private readonly ref = inject<MatDialogRef<TeamImportDialogComponent, boolean>>(MatDialogRef);
  readonly data = inject<TeamImportData | null>(MAT_DIALOG_DATA, { optional: true }) ?? { roster: false };
  private file: File | null = null;
  fileName = '';
  preview: TeamImportPreview | null = null;
  result: TeamImportResult | null = null;
  skipInvalid = false;
  addToRoster = this.data.roster;
  busy = false;
  error = '';

  statusText(status: string) { return STATUS[status] ?? status; }

  /** Con errores solo se puede confirmar si se eligió cargar las filas válidas. */
  get canConfirm() {
    const p = this.preview;
    if (!p || this.busy) return false;
    if (p.withErrors > 0 && !this.skipInvalid) return false;
    return p.toCreate > 0 || (this.addToRoster && p.existing > 0);
  }

  async download() {
    this.error = '';
    try {
      const blob = await firstValueFrom(this.members.importTemplate());
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'plantilla-equipo.xlsx';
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
    this.preview = null;
    this.skipInvalid = false;
    await this.run(async () => { this.preview = await firstValueFrom(this.members.importPreview(file)); });
  }

  async confirm() {
    if (!this.file || !this.canConfirm) return;
    await this.run(async () => {
      this.result = await firstValueFrom(this.members.importApply(this.file!, this.skipInvalid, this.addToRoster));
    });
  }

  close() { this.ref.close(!!this.result?.created || !!this.result?.addedToRoster); }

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
      this.ref.disableClose = !!this.result;
      this.change.markForCheck();
    }
  }
}
