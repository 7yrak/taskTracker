import { ABSENCE_TYPES } from '../../services/catalog.service';
import { MatDialog } from '@angular/material/dialog';
import { KovaAuth } from '../../core/kova-auth';
import { TeamImportDialogComponent } from '../shared/team-import-dialog/team-import-dialog.component';
import { REGIONS } from '../../shared/regions';
import { Component, ChangeDetectorRef, ElementRef, HostListener, Injector, ViewChild, afterNextRender, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpParams } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../../config/api.config';
import { ReportPdf } from '../../shared/report-pdf';
import { PdfMonth, calendarPdf } from './capacity-pdf';
import { ProjectViewComponent } from './project-view.component';

interface Member {id:number;name:string;minutes:number[];region:string;active:boolean}
interface Project {id:number;name:string;effortMinutes:number|null;startsOn:string|null;closed:boolean}
interface Allocation {projectId:number;project:string;percent:number;minutes:number}
interface Day {date:string;available:number;assigned:number;free:number;overload:number;status:string;allocations:Allocation[];absences:string[];away:number}
interface Person {member:Member;days:Day[]}
interface Board {start:string;end:string;projects:Project[];people:Person[];calendarDocumented:boolean}
interface Setup {people:Member[];projects:Project[];today:string}
interface RangeRow {id:number;memberId:number;projectId:number;startsOn:string;endsOn:string;percent:number}
interface Segment {projectId:number;project:string;startsOn:string;endsOn:string;percent:number}
interface Availability {member:Member;assignedUntil:string|null;freeFrom:string|null;freeBeyondHorizon:boolean;freePercentToday:number;availableMinutes30:number;freeMinutes30:number;segments:Segment[];todayStatus:string;backOn:string|null;upcoming:AbsenceRow[]}
interface Share {projectId:number;percent:number;top:number;height:number;ink:string}
interface Progress {projectId:number;name:string;effortMinutes:number;startsOn:string;consumedMinutes:number;plannedMinutes:number;remainingMinutes:number;excessMinutes:number;finish:string|null;contributions:{memberId:number;name:string;pastMinutes:number;futureMinutes:number}[]}
interface Overview {today:string;horizonEnd:string;people:Availability[];projects:Progress[];others:Member[]}
type View='project'|'monthly'|'daily'|'annual'|'availability'|'absences';
interface AbsenceRow {id:number;memberId:number;startsOn:string;endsOn:string;kind:string;fromMinute:number;toMinute:number;backupMemberId:number|null}
const palette=['#2f6fed','#e8590c','#2b9348','#9c36b5','#d6336c','#0c8599','#c9a400','#6741d9','#e03131','#5c940d','#1098ad','#a66a2c'];
const months=['Ene','Feb','Mar','Abr','May','Jun','Jul','Ago','Sep','Oct','Nov','Dic'];
const longMonths=['Enero','Febrero','Marzo','Abril','Mayo','Junio','Julio','Agosto','Septiembre','Octubre','Noviembre','Diciembre'];

@Component({selector:'app-capacity', imports:[CommonModule,FormsModule,ProjectViewComponent], templateUrl:'./capacity.component.html',styleUrl:'./capacity.component.scss'})
export class CapacityComponent {
    private readonly http=inject(HttpClient);
    private readonly cdr=inject(ChangeDetectorRef);
    private readonly dialog=inject(MatDialog);
    readonly auth=inject(KovaAuth);
    private readonly api=API_BASE_URL+'/capacity';
    private req=0;
    view:View='daily'; readonly now=signal(''); readonly loading=signal(false);
    readonly message=signal(''); readonly error=signal(''); readonly working=signal(false);
    readonly people=signal<Member[]>([]); readonly projects=signal<Project[]>([]);
    readonly board=signal<Board|null>(null);
    @ViewChild(ProjectViewComponent) private projectView?:ProjectViewComponent;
    readonly months=months; readonly longMonths=longMonths;
    readonly overview=signal<Overview|null>(null);
    readonly allDates=computed(()=>this.board()?.people[0]?.days??[]);
    readonly monthBands=computed(()=>{
        const bands:{label:string;span:number}[]=[];
        for(const d of this.allDates()){const l=longMonths[Number(d.date.slice(5,7))-1]+' '+d.date.slice(0,4);const last=bands[bands.length-1];if(last&&last.label===l)last.span++;else bands.push({label:l,span:1});}
        return bands;
    });
    readonly availabilityRows=computed(()=>[...(this.overview()?.people??[])].sort((a,b)=>(a.freeFrom??'9999').localeCompare(b.freeFrom??'9999')||a.member.name.localeCompare(b.member.name)));
    year=0;month=1;memberFilter=0;project=0; goTo=''; gridStart='';
    /** La grilla carga 52 semanas alrededor de la fecha elegida: se desliza hacia el pasado y el futuro. */
    readonly gridDays=364;
    @ViewChild('gridBox') private gridBox?:ElementRef<HTMLElement>;
    private readonly injector=inject(Injector);
    private shownStart='';
    private readonly titles=new WeakMap<Day,string>();
    private readonly styles=new WeakMap<Day,Record<string,string>>();
    private readonly weekdays=new Map<string,string>();
    private readonly shares=new WeakMap<Day,Share[]>();
    newPerson=0;
    sel:{memberId:number;a:number;b:number}|null=null; dragging=false;
    rangeFrom='';rangeTo='';rangeProject=0;rangePercent=50;personRanges:RangeRow[]=[];editingRange:number|null=null;
    /** Días marcados en el calendario, sobre los que actúan los botones de quitar. */
    selFrom='';selTo='';
    drawer:'range'|'calendar'|null=null;
    person:Member|null=null;
    scheduleNumbers:number[]=[]; region='CL';
    absenceStart='';absenceEnd='';absenceType='VACACIONES';duration:'FULL'|'AM'|'PM'|'HOURS'='FULL';absenceHours=2;
    absencePerson=0;absenceBackup=0;
    /** Edición en línea de una fila del registro de ausencias. */
    editingAbsence:number|null=null;
    ed={memberId:0,backupId:0,kind:'',startsOn:'',endsOn:'',duration:'FULL' as 'FULL'|'AM'|'PM'|'HOURS',hours:2};
    mode:'project'|'absence'='project';
    absences:AbsenceRow[]=[];
    holidayList:{date:string;region:string;label:string;manual:boolean}[]=[];
    closureDate='';closureRegion='CL';closureLabel='';
    get types(){return ABSENCE_TYPES.filter(t=>t.active).map(t=>[t.code,t.label]);}
    readonly regions=REGIONS;
    ngOnInit(){if(!this.types.some(t=>t[0]===this.absenceType))this.absenceType=this.types[0]?.[0]??'';void this.init();}
    useBaseSchedule(){return this.act(async()=>{await firstValueFrom(this.http.delete(this.api+'/people/'+this.person!.id+'/schedule'));this.drawer=null;},'Vuelve a usar la jornada base.');}
    private async init(){
        try{
            const setup=await firstValueFrom(this.http.get<Setup>(this.api+'/setup'));
            this.now.set(setup.today);this.year=Number(setup.today.slice(0,4));this.month=Number(setup.today.slice(5,7));
            this.goTo=setup.today;this.gridStart=this.windowStart(setup.today);this.people.set(setup.people);this.projects.set(setup.projects);
            this.project=setup.projects.find(p=>!p.closed)?.id??0;this.closureDate=setup.today;await this.reload();
        }catch(e){this.fail(e);}
    }
    private fail(e:unknown){
        const h=e as {status?:number;error?:{message?:string}|null};
        const status=h?.status;
        this.error.set(h?.error?.message || (status===409?'Hay un día con más de 100% asignado. Revisa sus excepciones.':status===401||status===403?'Tu sesión no permite esta acción.':'No se pudo completar la operación.'));
        this.cdr.markForCheck();
    }
    private iso(d:Date){return d.toISOString().slice(0,10);}
    add(s:string,n:number){const d=new Date(s+'T12:00:00Z');d.setUTCDate(d.getUTCDate()+n);return this.iso(d);}
    mon(s:string){const d=new Date(s+'T12:00:00Z');return this.add(s,-((d.getUTCDay()+6)%7));}
    label(s:string){return new Date(s+'T12:00:00Z').toLocaleDateString('es-CL',{weekday:'short',day:'numeric',month:'short',timeZone:'UTC'});}
    hours(m:number){return new Intl.NumberFormat('es-CL',{maximumFractionDigits:2}).format(m/60)+' h';}
    range(){
        const yy=this.year||Number(this.now().slice(0,4))||2027;
        if(this.view==='daily')return [this.gridStart,this.add(this.gridStart,this.gridDays-1)];
        if(this.view==='monthly'){
            const s=yy+'-'+String(this.month).padStart(2,'0')+'-01';const d=new Date(Date.UTC(yy,this.month,0,12));
            return [s,this.iso(d)];
        }
        return [yy+'-01-01',yy+'-12-31'];
    }
    async reload(){
        if(!this.now())return;
        const n=++this.req;this.loading.set(true);this.error.set('');
        if(this.view==='project'){this.loading.set(false);return;} // esa vista carga lo suyo
        try{
            if(this.view==='availability'||this.view==='daily'){
                const o=await firstValueFrom(this.http.get<Overview>(this.api+'/overview'));
                if(n!==this.req)return;
                this.overview.set(o);
                if(this.view==='availability')return;
            }
            if(this.view==='absences'){this.absenceStart=this.absenceStart||this.now();this.absenceEnd=this.absenceEnd||this.absenceStart;this.holidayList=await firstValueFrom(this.http.get<typeof this.holidayList>(this.api+'/holidays',{params:{year:this.now().slice(0,4)}}));await this.readAbsences();return;}
            const [from,to]=this.range();
            let params=new HttpParams().set('from',from).set('to',to);
            if(this.memberFilter)params=params.set('memberId',this.memberFilter);
            const board=await firstValueFrom(this.http.get<Board>(this.api+'/board',{params}));
            if(n!==this.req)return;
            this.board.set(board);this.projects.set(board.projects);
            if(this.view==='daily'&&this.shownStart!==from){this.shownStart=from;afterNextRender(()=>this.scrollGrid(),{injector:this.injector});}
        }catch(e){if(n===this.req)this.fail(e);}
        finally{if(n===this.req)this.loading.set(false);this.cdr.markForCheck();}
    }
    choose(v:View){this.view=v;this.shownStart='';this.drawer=null;this.message.set('');void this.reload();}
    changeYear(){
        this.goTo=this.now().startsWith(String(this.year))?this.now():this.year+'-01-01';
        this.gridStart=this.windowStart(this.goTo);void this.reload();
    }
    windowStart(d:string){return this.mon(this.add(d,-182));}
    jumpTo(d:string){
        if(!d||d<'2000-01-01')return;
        this.goTo=d;this.year=Number(d.slice(0,4));
        // Lejos de los bordes de lo cargado basta con desplazarse; si no, se vuelve a centrar.
        if(this.shownStart===this.gridStart&&d>=this.add(this.gridStart,28)&&d<=this.add(this.gridStart,this.gridDays-57)){this.scrollGrid();return;}
        this.gridStart=this.windowStart(d);this.shownStart='';void this.reload();
    }
    /** Borde derecho de la columna de nombres, que queda fija sobre los días. */
    private daysEdge(box:HTMLElement){return (box.querySelector<HTMLElement>('thead th.name')??box).getBoundingClientRect().right;}
    private scrollGrid(){
        const box=this.gridBox?.nativeElement;if(!box)return;
        const day=box.querySelector<HTMLElement>('th[data-date="'+this.mon(this.goTo)+'"]');
        if(day)box.scrollLeft+=day.getBoundingClientRect().left-this.daysEdge(box);
    }
    /** Tras deslizar, la fecha de arriba muestra el primer día visible. */
    syncDate(box:HTMLElement){
        const edge=this.daysEdge(box)+1;
        const first=Array.from(box.querySelectorAll<HTMLElement>('th[data-date]')).find(th=>th.getBoundingClientRect().right>edge);
        const date=first?.dataset['date'];
        if(date&&date!==this.mon(this.goTo)){this.goTo=date;this.year=Number(date.slice(0,4));}
    }
    shiftGrid(dir:number){this.jumpTo(this.add(this.goTo,dir*28));}
    async act(action:()=>Promise<unknown>, message:string, reload=true){
        if(this.working())return;
        this.working.set(true);this.error.set('');this.message.set('');
        try{await action();if(message)this.message.set(message);if(reload)await this.reload();}
        catch(e){this.fail(e);}finally{this.working.set(false);this.cdr.markForCheck();}
    }
    /** Abre la grilla en la fecha elegida (desde la vista Proyecto). */
    showInCalendar(date:string){this.goTo=date;this.year=Number(date.slice(0,4));this.gridStart=this.windowStart(date);this.choose('daily');}
    colorOf(id:number){const ids=this.projects().map(p=>p.id).sort((a,b)=>a-b);const i=ids.indexOf(id);return palette[(i<0?0:i)%palette.length];}
    /** Proyectos que se pueden elegir: los cerrados no se ofrecen, salvo el que ya está elegido al editar. */
    openOnes(keep?:number){return this.projects().filter(p=>!p.closed||this.editingRange!==null&&p.id===keep);}
    projectName(id:number){return this.projects().find(p=>p.id===id)?.name??'Proyecto';}
    cellStyle(d:Day){
        let style=this.styles.get(d);
        if(!style){style=this.buildStyle(d);this.styles.set(d,style);}
        return style;
    }
    private buildStyle(d:Day):Record<string,string>{
        if(!d.available||!d.allocations.length)return {};
        const parts:string[]=[];let acc=0;
        for(const a of d.allocations){const next=Math.min(100,acc+a.percent);parts.push(this.colorOf(a.projectId)+' '+acc+'% '+next+'%');acc=next;}
        if(acc<100)parts.push('transparent '+acc+'% 100%');
        return {background:'linear-gradient(to bottom,'+parts.join(',')+')'};
    }
    /** Porcentaje escrito sobre cada franja de color, en la misma posición que la franja. */
    cellShares(d:Day){
        let list=this.shares.get(d);
        if(!list){
            list=[];let top=0;
            for(const a of d.available?d.allocations:[]){
                const height=Math.min(100,top+a.percent)-top;
                if(height>0)list.push({projectId:a.projectId,percent:a.percent,top,height,ink:this.inkOn(this.colorOf(a.projectId))});
                top+=height;
            }
            this.shares.set(d,list);
        }
        return list;
    }
    inkOn(color:string){const n=parseInt(color.slice(1),16);return (n>>16)*0.299+((n>>8)&255)*0.587+(n&255)*0.114>140?'#111827':'#ffffff';}
    cellTitle(p:Person,d:Day){
        let title=this.titles.get(d);
        if(title===undefined){title=this.buildTitle(p,d);this.titles.set(d,title);}
        return title;
    }
    private buildTitle(p:Person,d:Day){
        const lines=[p.member.name+' · '+this.label(d.date)];
        if(d.status)lines.push(d.status);
        for(const a of d.allocations)if(a.percent)lines.push(a.project+' '+a.percent+'% ('+this.hours(a.minutes)+')');
        if(d.available)lines.push(this.hours(d.free)+' libres de '+this.hours(d.available));
        if(d.overload)lines.push('Sobrecarga '+this.hours(d.overload));
        return lines.join('\n');
    }
    startSel(p:Person,i:number,ev:Event){ev.preventDefault();this.sel={memberId:p.member.id,a:i,b:i};this.dragging=true;}
    overSel(p:Person,i:number){if(this.dragging&&this.sel&&this.sel.memberId===p.member.id)this.sel={...this.sel,b:i};}
    isSel(p:Person,i:number){const s=this.sel;return !!s&&s.memberId===p.member.id&&i>=Math.min(s.a,s.b)&&i<=Math.max(s.a,s.b);}
    @HostListener('document:mouseup') endSel(){
        if(!this.dragging)return;
        this.dragging=false;const s=this.sel;this.sel=null;if(!s)return;
        const person=this.board()?.people.find(p=>p.member.id===s.memberId);if(!person)return;
        const lo=Math.min(s.a,s.b),hi=Math.max(s.a,s.b);
        void this.openRange(person.member,person.days[lo].date,person.days[hi].date);
    }
    /** Carga el equipo desde Excel y, por defecto, lo deja en el planificador. Al cerrar se vuelve a leer todo. */
    importTeam(){
        this.dialog.open(TeamImportDialogComponent,{width:'900px',maxWidth:'96vw',data:{roster:true}}).afterClosed().subscribe(changed=>{
            if(!changed)return;
            void firstValueFrom(this.http.get<Setup>(this.api+'/setup')).then(setup=>this.people.set(setup.people)).catch(()=>undefined).then(()=>this.reload());
        });
    }
    addPerson(){
        if(!this.newPerson)return;
        const id=this.newPerson;
        return this.act(async()=>{await firstValueFrom(this.http.post(this.api+'/roster/'+id,{}));this.newPerson=0;},'Persona agregada al planificador.');
    }
    async removePerson(m:Member){
        if(this.working())return;
        this.working.set(true);this.error.set('');this.message.set('');
        try{await firstValueFrom(this.http.delete(this.api+'/roster/'+m.id));this.message.set(m.name+' salió del planificador.');await this.reload();}
        catch(e){
            if((e as {status?:number}).status===409)this.error.set(m.name+' tiene asignaciones vigentes. Quita o acorta sus asignaciones antes de sacarlo del planificador.');
            else this.fail(e);
        }finally{this.working.set(false);this.cdr.markForCheck();}
    }
    availability(id:number){return this.overview()?.people.find(x=>x.member.id===id);}
    async openRange(m:Member,from:string,to:string){
        this.person=m;this.drawer='range';this.mode='project';this.editingRange=null;this.selFrom=from;this.selTo=to;this.duration='FULL';this.error.set('');this.message.set('');
        this.rangeFrom=from;this.rangeTo=to;
        this.rangeProject=this.openOnes(this.rangeProject).some(p=>p.id===this.rangeProject)?this.rangeProject:this.openOnes()[0]?.id??0;
        const day=this.board()?.people.find(p=>p.member.id===m.id)?.days.find(d=>d.date===from);
        const used=day?.allocations.reduce((n,a)=>n+a.percent,0)??0;
        this.rangePercent=used<100?100-used:50;
        await Promise.all([this.readRanges(),this.readAbsences()]);
    }
    private async readRanges(){
        if(!this.person)return;
        try{
            this.personRanges=await firstValueFrom(this.http.get<RangeRow[]>(this.api+'/people/'+this.person.id+'/ranges',{params:{from:this.add(this.rangeFrom||this.now(),-366),to:this.add(this.rangeFrom||this.now(),540)}}));
            this.cdr.markForCheck();
        }catch(e){this.fail(e);}
    }
    rangeDay(){return this.board()?.people.find(p=>p.member.id===this.person?.id)?.days.find(d=>d.date===this.rangeFrom)??null;}
    saveRange(){
        if(!this.person)return;
        const pct=Number(this.rangePercent);
        const id=this.editingRange,min=id===null?0:1;
        if(!this.rangeProject||!this.rangeFrom||!this.rangeTo||this.rangeTo<this.rangeFrom||!Number.isInteger(pct)||pct<min||pct>100){
            this.error.set('Elige proyecto, un período válido y un porcentaje entero entre '+min+' y 100.');return;
        }
        const url=id===null?this.api+'/people/'+this.person.id+'/ranges':this.api+'/ranges/'+id;
        return this.act(async()=>{
            await firstValueFrom(this.http.put(url,{projectId:this.rangeProject,from:this.rangeFrom,to:this.rangeTo,percent:pct}));
            this.editingRange=null;
            await this.readRanges();
        },id!==null?'Cambios guardados.':pct===0?'Asignación quitada en ese período.':'Asignación guardada.');
    }
    private selectedDays(){
        const days=this.board()?.people.find(p=>p.member.id===this.person?.id)?.days??[];
        return days.filter(d=>d.date>=this.selFrom&&d.date<=this.selTo&&(d.available>0||d.absences.length>0));
    }
    /** Proyectos asignados en los días marcados, con sus porcentajes. */
    selectedProjects(){
        const found=new Map<number,Set<number>>();
        for(const d of this.selectedDays())for(const a of d.allocations){
            if(!found.has(a.projectId))found.set(a.projectId,new Set());
            found.get(a.projectId)!.add(a.percent);
        }
        return [...found].map(([id,percents])=>({id,percents:[...percents].map(p=>p+'%').join(' / ')}));
    }
    selectedAbsences(){return this.personAbsences().filter(a=>a.startsOn<=this.selTo&&a.endsOn>=this.selFrom);}
    removeDays(projectId?:number){
        let params=new HttpParams().set('from',this.selFrom).set('to',this.selTo);
        if(projectId)params=params.set('projectId',projectId);
        const what=projectId?this.projectName(projectId):'todos los proyectos';
        return this.act(async()=>{
            await firstValueFrom(this.http.delete(this.api+'/people/'+this.person!.id+'/days',{params}));
            this.editingRange=null;await this.readRanges();
        },'Se quitó '+what+' '+this.selectionName()+'.');
    }
    removeAbsenceDays(a:AbsenceRow){
        const params=new HttpParams().set('from',this.selFrom).set('to',this.selTo);
        return this.act(async()=>{
            await firstValueFrom(this.http.delete(this.api+'/absences/'+a.id+'/days',{params}));
            await this.readAbsences();
        },'Se quitó '+this.kindName(a.kind)+' '+this.selectionName()+'.');
    }
    selectionName(){return this.selFrom===this.selTo?'del '+this.fmt(this.selFrom):'entre el '+this.fmt(this.selFrom)+' y el '+this.fmt(this.selTo);}
    editRange(r:RangeRow){
        this.editingRange=r.id;this.error.set('');this.message.set('');
        this.rangeProject=r.projectId;this.rangeFrom=r.startsOn;this.rangeTo=r.endsOn;this.rangePercent=r.percent;
    }
    removeRange(id:number){
        return this.act(async()=>{await firstValueFrom(this.http.delete(this.api+'/ranges/'+id));if(this.editingRange===id)this.editingRange=null;await this.readRanges();},'Asignación eliminada.');
    }
    assignFromAvailability(a:Availability){
        const from=a.freeFrom??this.now();
        this.goTo=from;this.gridStart=this.windowStart(from);this.shownStart='';this.view='daily';
        void this.reload().then(()=>this.openRange(a.member,from,this.add(from,13)));
    }
    o2(){return this.overview()?.horizonEnd??'';}
    pct(a:Progress,minutes=a.consumedMinutes){return a.effortMinutes?Math.min(100,Math.round(minutes*100/a.effortMinutes)):0;}
    plannedPct(a:Progress){return Math.min(100-this.pct(a),this.pct(a,a.plannedMinutes));}
    fmt(s:string|null){return s?new Date(s+'T12:00:00Z').toLocaleDateString('es-CL',{weekday:'short',day:'numeric',month:'short',year:'numeric',timeZone:'UTC'}):'—';}
    dayNum(s:string){return Number(s.slice(8,10));}
    dow(s:string){
        let name=this.weekdays.get(s);
        if(!name){name=new Date(s+'T12:00:00Z').toLocaleDateString('es-CL',{weekday:'narrow',timeZone:'UTC'});this.weekdays.set(s,name);}
        return name;
    }
    openCalendar(p:Member){
        this.person=p; this.drawer='calendar';this.scheduleNumbers=p.minutes.map(x=>x/60);this.region=p.region;
        this.closureDate=this.goTo||this.now();this.closureRegion='CL';
    }
    openAbsence(m:Member){
        const from=this.goTo||this.now();
        void this.openRange(m,from,from).then(()=>{this.mode='absence';this.cdr.markForCheck();});
    }
    private async readAbsences(){
        // La vista de ausencias muestra el registro completo; el panel lateral, el entorno de la fecha seleccionada.
        const params:Record<string,string>=this.view==='absences'?{}
            :{from:this.add(this.rangeFrom||this.now(),-90),to:this.add(this.rangeFrom||this.now(),270)};
        try{
            this.absences=await firstValueFrom(this.http.get<AbsenceRow[]>(this.api+'/absences',{params}));
            this.cdr.markForCheck();
        }catch(e){this.fail(e);}
    }
    personAbsences(){return this.absences.filter(a=>a.memberId===this.person?.id);}
    backupName(id:number|null){return id?this.memberName(id):'—';}
    memberName(id:number){return this.people().find(m=>m.id===id)?.name??'Persona';}
    isHoliday(d:Day){return d.status.startsWith('Feriado');}
    awayTotals(p:Person,month?:number){
        const totals=new Map<string,number>();
        for(const d of p.days){
            if(!d.absences.length||month&&Number(d.date.slice(5,7))!==month)continue;
            const work=p.member.minutes[(new Date(d.date+'T12:00:00Z').getUTCDay()+6)%7];
            totals.set(d.absences[0],(totals.get(d.absences[0])??0)+d.away/work);
        }
        return [...totals].map(([kind,days])=>({kind,days:new Intl.NumberFormat('es-CL',{maximumFractionDigits:2}).format(days)}));
    }
    kindKnown(k:string){return this.types.some(t=>t[0]===k);}
    kindName(k:string){return ABSENCE_TYPES.find(t=>t.code===k)?.label??k;}
    kindCode(k:string){return ABSENCE_TYPES.find(t=>t.code===k)?.letter||'O';}
    kindColor(k:string){return ABSENCE_TYPES.find(t=>t.code===k)?.color||'#94a3b8';}
    kindInk(k:string){return this.inkOn(this.kindColor(k));}
    spanName(a:AbsenceRow){
        if(a.fromMinute===0&&a.toMinute===1440)return 'Día completo';
        if(a.toMinute===1440)return 'Medio día (tarde)';
        return this.hours(a.toMinute-a.fromMinute)+' desde el inicio de la jornada';
    }
    private saveAbsence(member:Member,from:string,to:string){
        if(!from||!to||to<from){this.error.set('Revisa las fechas de la ausencia.');return;}
        // Medio día se calcula sobre la jornada más larga de lunes a viernes de la persona.
        const half=Math.round(Math.max(...member.minutes.slice(0,5))/2);
        const span={FULL:[0,1440],AM:[0,half],PM:[half,1440],HOURS:[0,Math.round(this.absenceHours*60)]}[this.duration];
        if(span[1]<=span[0]){this.error.set('Indica cuántas horas dura la ausencia.');return;}
        if(this.absenceBackup&&this.absenceBackup===member.id){this.error.set('El backup debe ser otra persona.');return;}
        return this.act(async()=>{
            await firstValueFrom(this.http.post(this.api+'/absences',{memberId:member.id,startsOn:from,endsOn:to,kind:this.absenceType,fromMinute:span[0],toMinute:span[1],backupMemberId:this.absenceBackup||null}));
            this.absenceBackup=0;
            if(this.view!=='absences')await this.readAbsences();
        },'Ausencia registrada para '+member.name+': '+this.kindName(this.absenceType)+'.');
    }
    saveDrawerAbsence(){return this.person?this.saveAbsence(this.person,this.rangeFrom,this.rangeTo):undefined;}
    saveListAbsence(){
        const member=this.people().find(m=>m.id===this.absencePerson);
        if(!member){this.error.set('Elige a la persona.');return;}
        return this.saveAbsence(member,this.absenceStart,this.absenceEnd);
    }
    private halfDay(member:Member|undefined){return member?Math.round(Math.max(...member.minutes.slice(0,5))/2):0;}
    editAbsence(a:AbsenceRow){
        const half=this.halfDay(this.people().find(m=>m.id===a.memberId));
        let duration:'FULL'|'AM'|'PM'|'HOURS'='HOURS',hours=(a.toMinute-a.fromMinute)/60;
        if(a.fromMinute===0&&a.toMinute===1440){duration='FULL';hours=2;}
        else if(a.fromMinute===0&&a.toMinute===half){duration='AM';hours=2;}
        else if(a.toMinute===1440&&a.fromMinute===half){duration='PM';hours=2;}
        this.ed={memberId:a.memberId,backupId:a.backupMemberId??0,kind:a.kind,startsOn:a.startsOn,endsOn:a.endsOn,duration,hours};
        this.editingAbsence=a.id;this.error.set('');this.message.set('');
    }
    cancelAbsenceEdit(){this.editingAbsence=null;}
    saveAbsenceEdit(){
        const id=this.editingAbsence,e=this.ed,member=this.people().find(m=>m.id===e.memberId);
        if(id===null)return;
        if(!member||!e.startsOn||!e.endsOn||e.endsOn<e.startsOn){this.error.set('Revisa la persona y las fechas de la ausencia.');return;}
        const half=this.halfDay(member);
        const span={FULL:[0,1440],AM:[0,half],PM:[half,1440],HOURS:[0,Math.round(e.hours*60)]}[e.duration];
        if(span[1]<=span[0]){this.error.set('Indica cuántas horas dura la ausencia.');return;}
        if(e.backupId&&e.backupId===e.memberId){this.error.set('El backup debe ser otra persona.');return;}
        return this.act(async()=>{
            await firstValueFrom(this.http.put(this.api+'/absences/'+id,{memberId:e.memberId,startsOn:e.startsOn,endsOn:e.endsOn,kind:e.kind,fromMinute:span[0],toMinute:span[1],backupMemberId:e.backupId||null}));
            this.editingAbsence=null;
        },'Ausencia actualizada para '+member.name+'.');
    }
    saveSchedule(){return this.act(()=>firstValueFrom(this.http.put(this.api+'/people/'+this.person!.id+'/schedule',{minutes:this.scheduleNumbers.map(h=>Math.round(h*60)),region:this.region})),'Jornada guardada.');}
    deleteAbsence(id:number){
        if(this.editingAbsence===id)this.editingAbsence=null;
        return this.act(async()=>{await firstValueFrom(this.http.delete(this.api+'/absences/'+id));if(this.view!=='absences')await this.readAbsences();},'Ausencia retirada.');
    }
    saveHoliday(){return this.act(()=>firstValueFrom(this.http.put(this.api+'/holidays',{date:this.closureDate,region:this.closureRegion,label:this.closureLabel})),'Feriado complementario guardado.');}
    totals(days:Day[], month?:number){
        const t={available:0,assigned:0,free:0,overload:0};const projects=new Map<string,number>();
        for(const day of days){if(month&&Number(day.date.slice(5,7))!==month)continue;
            t.available+=day.available;t.assigned+=day.assigned;t.free+=day.free;t.overload+=day.overload;
            for(const a of day.allocations)if(a.minutes)projects.set(a.project,(projects.get(a.project)??0)+a.minutes);
        }
        return {...t,projects:[...projects]};
    }
    monthlyAt(m:number){this.month=m;this.choose('monthly');}
    canExport(){
        if(this.loading())return false;
        if(this.view==='project')return !!this.project;
        return this.view==='availability'?!!this.overview():this.view==='absences'?true:!!this.board();
    }
    async export(){
        if(!this.year||!this.canExport())return;
        let params=new HttpParams().set('year',this.year).set('month',this.month);
        if(this.view==='project')params=params.set('projectId',this.project);
        else if(this.memberFilter)params=params.set('memberId',this.memberFilter);
        try{
            const blob=await firstValueFrom(this.http.get(this.api+'/excel/'+this.view,{params,responseType:'blob'}));
            const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;
            a.download=this.fileName()+'.xlsx';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
        }catch(e){this.fail(e);}
    }
    private fileName(){
        const suffix=this.view==='project'?this.projectName(this.project).normalize('NFD').replace(/[^a-zA-Z0-9]+/g,'-').toLowerCase()
            :this.view==='monthly'?this.year+'-'+String(this.month).padStart(2,'0'):this.view==='daily'||this.view==='availability'||this.view==='absences'?this.now():String(this.year);
        return 'tasktracker-capacidad-'+{daily:'calendario',availability:'disponibilidad',absences:'ausencias',project:'proyecto',monthly:'mensual',annual:'anual'}[this.view]+'-'+suffix;
    }
    exportPdf(){
        if(!this.canExport())return;
        const doc=this.buildPdf();
        if(doc)doc.save(this.fileName()+'.pdf');
        else this.error.set('No hay datos para el PDF.');
    }
    private buildPdf(){
        if(this.view==='daily')return this.dailyPdf();
        if(this.view==='availability'){
            const o=this.overview()!;
            const r=new ReportPdf('Capacidad · Disponibilidad','Al '+this.fmt(o.today));
            r.table('Personas',['Persona','Asignado hasta','Libre desde','Asignaciones','Libre próx. 30 días'],this.availabilityRows().map(a=>[
                a.member.name,a.assignedUntil?this.fmt(a.assignedUntil):'Sin asignaciones',
                a.freeBeyondHorizon?'Después de '+this.fmt(o.horizonEnd):a.freeFrom===o.today?'Ya está libre':this.fmt(a.freeFrom),
                a.segments.map(s=>s.project+' '+s.percent+'% · '+this.fmt(s.startsOn)+' a '+this.fmt(s.endsOn)).join('\n'),
                this.hours(a.freeMinutes30)]));
            r.table('Avance de horas por proyecto',['Proyecto','Totales','Consumidas','Planificadas','Sin asignar','Término estimado'],o.projects.map(p=>[
                p.name,this.hours(p.effortMinutes),this.hours(p.consumedMinutes),this.hours(p.plannedMinutes),this.hours(p.remainingMinutes),p.finish?this.fmt(p.finish):'Sin fecha']));
            return r.finish();
        }
        if(this.view==='absences'){
            const r=new ReportPdf('Capacidad · Vacaciones y ausencias','Registro completo');
            r.table('Ausencias',['Persona','Tipo','Desde','Hasta','Duración','Backup'],this.absences.map(a=>[this.memberName(a.memberId),this.kindName(a.kind),this.fmt(a.startsOn),this.fmt(a.endsOn),this.spanName(a),a.backupMemberId?this.memberName(a.backupMemberId):'—']));
            r.table('Feriados',['Fecha','Feriado'],this.holidayList.map(h=>[this.fmt(h.date),h.label]));
            return r.finish();
        }
        if(this.view==='project'){
            const d=this.projectView?.detail();if(!d)return null;
            const r=new ReportPdf('Proyecto · '+d.project.name,this.projectView!.status(d).text,[
                {label:'Horas totales',value:d.project.effortMinutes?this.hours(d.project.effortMinutes):'—'},
                {label:'Consumidas hasta ayer',value:this.hours(d.past)},
                {label:'Planificadas desde hoy',value:this.hours(d.future)},
                {label:'Sin asignar',value:d.project.effortMinutes?this.hours(d.remaining):'—'}]);
            r.table('Equipo',['Persona','Hoy','Consumidas','Planificadas','Total'],d.members.map(m=>[m.name,m.percentToday?m.percentToday+'%':'—',this.hours(m.pastMinutes),this.hours(m.futureMinutes),this.hours(m.pastMinutes+m.futureMinutes)]));
            r.table('Horas por mes',['Mes',...d.members.map(m=>m.name),'Total'],d.months.map(x=>[this.projectView!.monthName(x.month),...d.members.map(m=>x.byMember[m.memberId]?this.hours(x.byMember[m.memberId]):'—'),this.hours(x.pastMinutes+x.futureMinutes)]));
            r.table('Períodos asignados',['Persona','Desde','Hasta','%','Horas'],d.periods.map(p=>[p.name,this.fmt(p.startsOn),this.fmt(p.endsOn),p.percent+'%',this.hours(p.minutes)]));
            return r.finish();
        }
        const board=this.board()!;
        if(this.view==='monthly'){
            const r=new ReportPdf('Capacidad · Mensual',longMonths[this.month-1]+' '+this.year);
            r.table('Equipo',['Persona','Disponible','Asignado','Libre','Sobrecarga','Proyectos','Ausencias'],board.people.map(p=>{const t=this.totals(p.days);
                return [p.member.name,this.hours(t.available),this.hours(t.assigned),this.hours(t.free),this.hours(t.overload),t.projects.map(v=>v[0]+' · '+this.hours(v[1])).join('\n'),
                    this.awayTotals(p).map(x=>this.kindName(x.kind)+' · '+x.days+' d').join('\n')];}));
            return r.finish();
        }
        const r=new ReportPdf('Capacidad · Ocupación anual',String(this.year));
        r.table('Porcentaje de las horas disponibles que está asignado',['Persona',...months],board.people.map(p=>[p.member.name,...months.map((_,i)=>{
            const t=this.totals(p.days,i+1);return t.available?Math.round(t.assigned*100/t.available)+'%':'—';})]));
        return r.finish();
    }
    /** El mes que se está viendo y los dos siguientes. */
    private dailyPdf(){
        const board=this.board()!;
        const pages:PdfMonth[]=[];const legend=new Map<string,string>();
        let [y,m]=[Number(this.goTo.slice(0,4)),Number(this.goTo.slice(5,7))];
        for(let i=0;i<3;i++,m++){
            if(m>12){m=1;y++;}
            const prefix=y+'-'+String(m).padStart(2,'0');
            const dates=this.allDates().filter(d=>d.date.startsWith(prefix));
            if(!dates.length)continue;
            const rows:PdfMonth['rows']=[];
            for(const person of board.people){
                const days=person.days.filter(d=>d.date.startsWith(prefix));
                const lines=[...new Set(days.flatMap(d=>d.allocations.map(a=>a.projectId)))];
                if(days.some(d=>d.absences.length))lines.push(-1);
                if(!lines.length)lines.push(0);
                lines.forEach((line,n)=>rows.push({person:n?'':person.member.name,
                    project:line===-1?'Ausencias':line===0?'Sin asignaciones':this.projectName(line),
                    cells:days.map(d=>{
                        if(this.isHoliday(d)){legend.set('F · Feriado','#a5b4fc');return {text:'F',fill:'#a5b4fc'};}
                        if(line===-1&&d.absences.length){const k=d.absences[0];legend.set(this.kindCode(k)+' · '+this.kindName(k),this.kindColor(k));return {text:this.kindCode(k),fill:this.kindColor(k)};}
                        if(!d.available&&!d.absences.length)return {text:'',fill:'#e2e8f0'};
                        const a=d.available?d.allocations.find(x=>x.projectId===line):undefined;
                        if(!a)return {text:''};
                        legend.set(a.project,this.colorOf(line));return {text:String(a.percent),fill:this.colorOf(line)};
                    })}));
            }
            pages.push({title:longMonths[m-1]+' '+y,days:dates.map(d=>String(this.dayNum(d.date))),rows});
        }
        if(!pages.length||!board.people.length)return null;
        legend.set('Sin jornada','#e2e8f0');
        return calendarPdf(pages,[...legend].map(([label,fill])=>({label,fill})));
    }
}
