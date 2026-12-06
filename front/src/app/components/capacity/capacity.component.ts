import { Component, ChangeDetectorRef, ElementRef, ViewChild, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpParams } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../../config/api.config';

interface Member {id:number;name:string;minutes:number[];region:string}
interface Project {id:number;name:string;effortMinutes:number|null;startsOn:string|null}
interface Allocation {projectId:number;project:string;percent:number;minutes:number}
interface Day {date:string;available:number;assigned:number;free:number;overload:number;status:string;allocations:Allocation[]}
interface Person {member:Member;days:Day[]}
interface Board {start:string;end:string;projects:Project[];people:Person[];calendarDocumented:boolean}
interface Setup {people:Member[];projects:Project[];today:string}
interface Forecast {project:Project;assignedInWeek:number;planned:number;remaining:number;finish:string|null;contributions:{memberId:number;weeklyMinutes:number;forecastMinutes:number;name:string}[]}
interface EditRow {projectId:number;percent:number}
interface CopyRow {memberId:number;name:string;rules:number;minutes:number;daysUnavailable:number;alreadyPlanned:boolean}
type View='project'|'monthly'|'daily'|'annual';
const months=['Ene','Feb','Mar','Abr','May','Jun','Jul','Ago','Sep','Oct','Nov','Dic'];
const longMonths=['Enero','Febrero','Marzo','Abril','Mayo','Junio','Julio','Agosto','Septiembre','Octubre','Noviembre','Diciembre'];

@Component({selector:'app-capacity', imports:[CommonModule,FormsModule], templateUrl:'./capacity.component.html',styleUrl:'./capacity.component.scss'})
export class CapacityComponent {
    private readonly http=inject(HttpClient);
    private readonly cdr=inject(ChangeDetectorRef);
    private readonly api=API_BASE_URL+'/capacity';
    private readonly dailyWidth=154;
    private req=0;
    @ViewChild('dayScroll') dayScroll?:ElementRef<HTMLElement>;
    view:View='daily'; readonly now=signal(''); readonly loading=signal(false);
    readonly message=signal(''); readonly error=signal(''); readonly working=signal(false);
    readonly people=signal<Member[]>([]); readonly projects=signal<Project[]>([]);
    readonly board=signal<Board|null>(null); readonly forecast=signal<Forecast|null>(null);
    readonly offset=signal(0); readonly months=months; readonly longMonths=longMonths;
    readonly allDates=computed(()=>this.board()?.people[0]?.days??[]);
    readonly dayWindow=computed(()=>this.allDates().slice(this.offset(),this.offset()+16));
    readonly beforeWidth=computed(()=>this.offset()*this.dailyWidth);
    readonly afterWidth=computed(()=>Math.max(0,this.allDates().length-this.offset()-16)*this.dailyWidth);
    year=0;month=1;memberFilter=0;project=0; week=''; goTo='';
    projectHours:number|null=null;projectStart='';
    drawer:'assign'|'copy'|'calendar'|null=null;
    person:Member|null=null; day:Day|null=null; basis:'WEEK'|'DAY'='WEEK';
    edits:EditRow[]=[]; original:number[]=[]; date='';
    copyPerson=0; copyRows:CopyRow[]=[];
    scheduleNumbers:number[]=[]; region='CL';
    absenceStart='';absenceEnd='';absenceType='VACACIONES';fullDay=true;absenceFrom=0;absenceHours=4;
    absences:{id:number;memberId:number;startsOn:string;endsOn:string;kind:string;fromMinute:number;toMinute:number}[]=[];
    closureDate='';closureRegion='CL';closureLabel='';
    readonly types=[['VACACIONES','Vacaciones'],['LICENCIA','Licencia médica'],['ADMINISTRATIVO','Día administrativo'],['PERMISO','Permiso o salida'],['OTRA','Otra ausencia']];
    readonly regions=[['CL','Solo nacionales'],['CL-AP','Arica y Parinacota'],['CL-TA','Tarapacá'],['CL-AN','Antofagasta'],['CL-AT','Atacama'],['CL-CO','Coquimbo'],['CL-VS','Valparaíso'],['CL-RM','Metropolitana'],['CL-LI','O’Higgins'],['CL-ML','Maule'],['CL-NB','Ñuble'],['CL-BI','Biobío'],['CL-AR','Araucanía'],['CL-LR','Los Ríos'],['CL-LL','Los Lagos'],['CL-AI','Aysén'],['CL-MA','Magallanes']];
    ngOnInit(){void this.init();}
    private async init(){
        try{
            const setup=await firstValueFrom(this.http.get<Setup>(this.api+'/setup'));
            this.now.set(setup.today);this.year=Number(setup.today.slice(0,4));this.month=Number(setup.today.slice(5,7));
            this.week=this.mon(setup.today);this.goTo=setup.today;this.people.set(setup.people);this.projects.set(setup.projects);
            this.project=setup.projects[0]?.id??0;this.closureDate=setup.today;await this.reload(true);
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
        if(this.view==='project')return [this.mon(this.week),this.add(this.mon(this.week),6)];
        if(this.view==='monthly'){
            const s=yy+'-'+String(this.month).padStart(2,'0')+'-01';const d=new Date(Date.UTC(yy,this.month,0,12));
            return [s,this.iso(d)];
        }
        return [yy+'-01-01',yy+'-12-31'];
    }
    async reload(jump=false){
        if(!this.now())return;
        const n=++this.req;this.loading.set(true);this.error.set('');
        try{
            const [from,to]=this.range();
            let params=new HttpParams().set('from',from).set('to',to);
            if(this.memberFilter&&this.view!=='project')params=params.set('memberId',this.memberFilter);
            const [board, forecast]=await Promise.all([
                firstValueFrom(this.http.get<Board>(this.api+'/board',{params})),
                this.view==='project'&&this.project?firstValueFrom(this.http.get<Forecast>(this.api+'/project/'+this.project,{
                    params:{week:this.week,through:(Number(this.week.slice(0,4))+1)+'-12-31'}})):Promise.resolve(null)
            ]);
            if(n!==this.req)return;
            this.board.set(board);this.projects.set(board.projects);this.forecast.set(forecast);
            if(forecast){this.projectHours=forecast.project.effortMinutes===null?null:forecast.project.effortMinutes/60;this.projectStart=forecast.project.startsOn??this.week;}
            if(jump&&this.view==='daily')setTimeout(()=>this.jumpTo(this.goTo),0);
        }catch(e){if(n===this.req)this.fail(e);}
        finally{if(n===this.req)this.loading.set(false);this.cdr.markForCheck();}
    }
    choose(v:View){this.view=v;this.drawer=null;this.message.set('');this.offset.set(0);void this.reload(v==='daily');}
    changeYear(){
        this.goTo=this.year+'-01-01';this.offset.set(0);void this.reload(true);
    }
    jumpTo(d:string){
        if(!d)return;
        if(Number(d.slice(0,4))!==this.year){this.year=Number(d.slice(0,4));this.goTo=d;void this.reload(true);return;}
        const i=this.allDates().findIndex(x=>x.date===d);
        if(i>=0&&this.dayScroll){this.dayScroll.nativeElement.scrollLeft=i*this.dailyWidth;this.scrolled();}
    }
    scrolled(){this.offset.set(Math.max(0,Math.floor((this.dayScroll?.nativeElement.scrollLeft??0)/this.dailyWidth)-1));}
    stepWeek(n:number){this.week=this.add(this.mon(this.week),n*7);if(this.view==='project')void this.reload();else {this.goTo=this.week;this.jumpTo(this.week);}}
    async act(action:()=>Promise<unknown>, message:string, reload=true){
        if(this.working())return;
        this.working.set(true);this.error.set('');this.message.set('');
        try{await action();if(message)this.message.set(message);if(reload)await this.reload();}
        catch(e){this.fail(e);}finally{this.working.set(false);this.cdr.markForCheck();}
    }
    saveProject(){
        if(!this.projectHours||!this.projectStart){this.error.set('Ingresa las horas del proyecto y su fecha de inicio.');return;}
        return this.act(()=>firstValueFrom(this.http.put(this.api+'/project/'+this.project,{effortMinutes:Math.round(this.projectHours!*60),startsOn:this.projectStart})),'Horas totales del proyecto guardadas.');
    }
    async openAssign(p:Member,d:Day|null,basis:'WEEK'|'DAY'){
        this.person=p;this.day=d;this.basis=basis;this.date=d?.date??this.mon(this.visibleDate());
        this.drawer='assign';this.error.set('');
        this.edits=d?.allocations.map(v=>({projectId:v.projectId,percent:v.percent}))??[];
        this.original=this.edits.map(x=>x.projectId);
        if(basis==='WEEK'){
            try{
                this.edits=await firstValueFrom(this.http.get<EditRow[]>(this.api+'/people/'+p.id+'/rules',{params:{date:this.date,basis}}));
                this.original=this.edits.map(x=>x.projectId);this.cdr.markForCheck();
            }catch(e){this.fail(e);}
        }
    }
    addEdit(){
        const selected=new Set(this.edits.map(x=>x.projectId));const p=this.projects().find(x=>!selected.has(x.id));
        if(p)this.edits=[...this.edits,{projectId:p.id,percent:Math.max(0,100-this.sumEdits())}];
    }
    sumEdits(){return this.edits.reduce((n,r)=>n+(Number(r.percent)||0),0);}
    saveRules(){
        if(!this.person)return;
        if(this.sumEdits()>100||this.edits.some(r=>r.percent<0||!Number.isInteger(r.percent))||new Set(this.edits.map(x=>x.projectId)).size!==this.edits.length){
            this.error.set('Usa porcentajes enteros sin repetir proyectos. El total no debe superar 100%.');return;
        }
        const keep=this.edits.map(x=>({...x}));
        if(this.basis==='DAY')for(const id of this.original)if(!keep.some(x=>x.projectId===id))keep.push({projectId:id,percent:0});
        const body={date:this.date,basis:this.basis,projects:keep};
        return this.act(async()=>{await firstValueFrom(this.http.put(this.api+'/people/'+this.person!.id+'/assignments',body));this.drawer=null;},
          this.basis==='WEEK'?'Semana guardada; se conservaron los ajustes de días específicos.':'Día guardado.');
    }
    async openCopy(){
        this.drawer='copy';this.copyPerson=this.memberFilter;this.week=this.mon(this.visibleDate());await this.previewCopy(false);
    }
    async previewCopy(confirm:boolean){
        if(!this.week)return;
        return this.act(async()=>{
            this.copyRows=await firstValueFrom(this.http.post<CopyRow[]>(this.api+'/copy-week',{week:this.week,memberId:this.copyPerson||null,confirm}));
            if(confirm){const count=this.copyRows.filter(x=>!x.alreadyPlanned).length;this.message.set('Personas copiadas: '+count+'. Se omitieron los planes existentes y los conflictos.');}
        },'',confirm);
    }
    openCalendar(p:Member){
        this.person=p; this.drawer='calendar';this.scheduleNumbers=p.minutes.map(x=>x/60);this.region=p.region;
        this.absenceStart=this.goTo||this.now();this.absenceEnd=this.absenceStart;this.closureDate=this.absenceStart;this.closureRegion='CL';
        void this.readAbsences();
    }
    private async readAbsences(){
        try{
            const rows=await firstValueFrom(this.http.get<typeof this.absences>(this.api+'/absences',{params:{from:this.year+'-01-01',to:this.year+'-12-31'}}));
            this.absences=rows.filter(x=>x.memberId===this.person?.id);this.cdr.markForCheck();
        }catch(e){this.fail(e);}
    }
    saveSchedule(){return this.act(()=>firstValueFrom(this.http.put(this.api+'/people/'+this.person!.id+'/schedule',{minutes:this.scheduleNumbers.map(h=>Math.round(h*60)),region:this.region})),'Jornada guardada.');}
    addAbsence(){
        const m=this.fullDay?0:Math.round(this.absenceFrom*60),n=this.fullDay?1440:m+Math.round(this.absenceHours*60);
        return this.act(async()=>{await firstValueFrom(this.http.post(this.api+'/absences',{memberId:this.person!.id,startsOn:this.absenceStart,endsOn:this.absenceEnd,kind:this.absenceType,fromMinute:m,toMinute:n}));await this.readAbsences();},'Ausencia registrada; la proyección se recalculó.');
    }
    deleteAbsence(id:number){
        return this.act(async()=>{await firstValueFrom(this.http.delete(this.api+'/absences/'+id));await this.readAbsences();},'Ausencia retirada.');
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
    weeklyMinutes(f:Forecast,id:number){return f.contributions.find(c=>c.memberId===id)?.weeklyMinutes??0;}
    visibleDate(){return this.allDates()[Math.floor((this.dayScroll?.nativeElement.scrollLeft??0)/this.dailyWidth)]?.date || this.goTo || this.now();}
    forProject(p:Person){return p.days.some(d=>d.allocations.some(a=>a.projectId===this.project));}
    planFor(d:Day){return d.allocations.find(a=>a.projectId===this.project);}
    monthlyAt(m:number){this.month=m;this.choose('monthly');}
    async export(){
        if(!this.year||this.view==='project'&&!this.project)return;
        let params=new HttpParams().set('year',this.year).set('month',this.month);
        if(this.view==='project')params=params.set('week',this.week).set('projectId',this.project);
        if(this.memberFilter&&this.view!=='project')params=params.set('memberId',this.memberFilter);
        try{
            const blob=await firstValueFrom(this.http.get(this.api+'/excel/'+this.view,{params,responseType:'blob'}));
            const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;
            a.download='tasktracker-capacidad-'+this.view+'-'+this.year+'.xlsx';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
        }catch(e){this.fail(e);}
    }
}
