import { CellHookData } from 'jspdf-autotable';
import { ReportPdf } from '../../shared/report-pdf';

type Rgb = [number, number, number];
const rgb = (hex: string): Rgb => { const n = parseInt(hex.slice(1), 16); return [n >> 16, (n >> 8) & 255, n & 255]; };
const ink = (hex: string): Rgb => { const [r, g, b] = rgb(hex); return r * 0.299 + g * 0.587 + b * 0.114 > 140 ? [17, 24, 39] : [255, 255, 255]; };

export interface PdfCell { text: string; fill?: string }
export interface PdfMonth { title: string; days: string[]; rows: { person: string; project: string; cells: PdfCell[] }[] }

/** Calendario de un mes por página: una fila por persona y proyecto, con los días pintados. */
export function calendarPdf(months: PdfMonth[], legend: { label: string; fill: string }[]) {
  const report = new ReportPdf('Capacidad · Equipo por día', months.map(m => m.title).join(' · '));
  months.forEach((month, index) => {
    if (index) report.newPage();
    const width = 202 / month.days.length;
    report.table(month.title, ['Persona', 'Proyecto', ...month.days],
      month.rows.map(r => [r.person, r.project, ...r.cells.map(c => c.text)]), {
        theme: 'grid', alternateRowStyles: {},
        styles: { fontSize: 6.5, cellPadding: 0.8, halign: 'center', valign: 'middle', lineWidth: 0.1, lineColor: [203, 213, 225], overflow: 'ellipsize' },
        headStyles: { fillColor: [3, 105, 161], textColor: 255, fontSize: 6.5, cellPadding: 0.8 },
        columnStyles: {
          0: { cellWidth: 30, halign: 'left', fontStyle: 'bold' }, 1: { cellWidth: 37, halign: 'left' },
          ...Object.fromEntries(month.days.map((_, i) => [i + 2, { cellWidth: width }])),
        },
        didParseCell: (data: CellHookData) => {
          if (data.section !== 'body' || data.column.index < 2) return;
          const fill = month.rows[data.row.index]?.cells[data.column.index - 2]?.fill;
          if (fill) { data.cell.styles.fillColor = rgb(fill); data.cell.styles.textColor = ink(fill); }
        },
      });
  });
  report.table('Leyenda', ['', 'Significado'], legend.map(l => ['', l.label]), {
    tableWidth: 90, columnStyles: { 0: { cellWidth: 12 } }, alternateRowStyles: {},
    styles: { fontSize: 8, cellPadding: 1.5 },
    didParseCell: (data: CellHookData) => {
      if (data.section === 'body' && data.column.index === 0) data.cell.styles.fillColor = rgb(legend[data.row.index].fill);
    },
  });
  return report.finish();
}
