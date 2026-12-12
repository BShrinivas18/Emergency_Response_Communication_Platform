import { ChangeDetectionStrategy,Component,OnInit,OnDestroy,inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { firstValueFrom,timeout } from 'rxjs';
import { DispatchClient,DispatchCase,Detail,DispatchEvent,stageLabel } from '../../../core/services/dispatch.service';
import { BoardReport, IncidentManagementService } from '../../../core/services/incident-management.service';
import { LocationService,AddressCandidate } from '../../../core/services/location.service';
import { ResponderType } from '../../../core/services/responder.service';
@Component({selector:'app-incident-management',imports:[CommonModule,FormsModule],templateUrl:'./incident-management.component.html',changeDetection:ChangeDetectionStrategy.Eager})
export class IncidentManagementComponent implements OnInit,OnDestroy {
 private dispatch=inject(DispatchClient); private reports=inject(IncidentManagementService); private places=inject(LocationService);
 private timer?:ReturnType<typeof setInterval>; private loading=false; private selection=0;
 rows:BoardReport[]=[]; cases=new Map<number,DispatchCase>(); alerts:DispatchEvent[]=[]; selected?:BoardReport; detail?:Detail;
 readonly types=Object.values(ResponderType); readonly label=stageLabel;
 filter=''; capability=''; priority='STANDARD'; count=1; reason=''; originalId?:number; query=''; matches:AddressCandidate[]=[];
 boardWarning=''; dispatchAvailable=false;
 pending=false; message=''; action='TRIAGE';
 ngOnInit(){void this.refresh();this.timer=setInterval(()=>void this.refresh(),7000);}
 ngOnDestroy(){clearInterval(this.timer);this.selection++;}
 get visible(){const q=this.filter.toLowerCase().trim();return this.rows.filter(r=>(r.incidentId+' '+r.type+' '+(r.address || '')).toLowerCase().includes(q));}
 async refresh(){if(this.loading || this.pending)return;this.loading=true;
  try {
   const warnings: string[] = [];
   const reports = firstValueFrom(this.reports.boardReports().pipe(timeout(15000))).then(rows => {
    this.rows = rows.sort((a,b) => b.incidentId-a.incidentId);
   }).catch(() => { warnings.push('Report list unavailable. Showing the last refresh.'); });
   const cases = firstValueFrom(this.dispatch.cases().pipe(timeout(15000))).then(rows => {
    this.cases = new Map(rows.map(c => [c.incidentId,c])); this.dispatchAvailable = true;
   }).catch(() => {
    this.dispatchAvailable = false; this.detail = undefined;
    warnings.push('Dispatch is unavailable. Live stages and actions will return when it reconnects.');
   });
   const alerts = firstValueFrom(this.dispatch.alerts().pipe(timeout(15000))).then(rows => { this.alerts = rows; })
    .catch(() => { this.alerts = []; warnings.push('Dispatch notifications unavailable.'); });
   await Promise.all([reports,cases,alerts]);
   this.boardWarning = warnings.join(' ');
   if(this.selected){this.selected=this.rows.find(r=>r.incidentId===this.selected?.incidentId);await this.loadDetail();}
  } finally {this.loading=false;}
 }
 rowStage(r:BoardReport):string {
  if(r.simulator)return 'Simulator report';
  if(this.dispatchAvailable && this.cases.has(r.incidentId))return this.label(this.cases.get(r.incidentId)!.stage);
  switch(r.dispatchDelivery){
   case 'DELIVERED':return 'Delivered to dispatch';
   case 'AWAITING_ACK':return 'Awaiting dispatch confirmation';
   default:return 'Received · dispatch pending';
  }
 }
 choose(r:BoardReport){this.selection++;this.selected=r;this.detail=undefined;this.matches=[];this.reason='';this.message='';this.originalId=undefined;
  this.query=r.address || '';const c=this.cases.get(r.incidentId);this.capability=c?.capability || '';this.priority=c?.priority || 'STANDARD';this.count=1;
  this.action=c?.stage==='TRIAGE_PENDING'?'TRIAGE':c?.stage==='RESOLVED'?'CLOSE':'ADD';void this.loadDetail();}
 private async loadDetail(){const id=this.selected?.incidentId,key=this.selection;if(!id || !this.dispatchAvailable || !this.cases.has(id))return;
  const d=await firstValueFrom(this.dispatch.detail(id).pipe(timeout(15000))).catch(()=>undefined);
  if(key!==this.selection || this.pending)return;
  if(d && (!this.detail || this.detail.incident.stage !== d.incident.stage)) {
    const stage=d.incident.stage;
    if(!this.detail) {this.capability=d.incident.capability;this.priority=d.incident.priority;}
    if(!this.detail || this.action==='TRIAGE' || stage==='RESOLVED')
      this.action=stage==='TRIAGE_PENDING'?'TRIAGE':stage==='RESOLVED'?'CLOSE':'ADD';
  }
  this.detail=d;}
 async find(){this.pending=true;try{this.matches=await firstValueFrom(this.places.searchPlaces(this.query));this.message=this.matches.length?'Choose the verified location.':'No verified place found.';}catch{this.message='Search unavailable.';}finally{this.pending=false;}}
 async confirm(p:AddressCandidate){if(!this.selected)return;this.pending=true;try{await firstValueFrom(this.reports.confirmPlace(this.selected.incidentId,p.id));this.matches=[];this.message='Location confirmed.';}catch{this.message='Location change could not be confirmed.';}finally{this.pending=false;await this.refresh();}}
 async apply(){if(!this.detail || this.pending || !this.reason.trim())return;this.pending=true;
  try{this.detail=await firstValueFrom(this.dispatch.command(this.detail.incident.incidentId,{action:this.action,capability:this.capability,priority:this.priority,count:this.count,reason:this.reason,originalId:this.originalId,revision:this.detail.incident.revision}));this.reason='';this.action=this.detail.incident.stage==='RESOLVED'?'CLOSE':'ADD';this.message='Change recorded.';}
  catch(e:any){this.message=e.status===409?'The case changed or this action is unavailable. Review its current state.':'Check the location, count and reason, then try again.';}
  finally{this.pending=false;await this.refresh();}}
}
