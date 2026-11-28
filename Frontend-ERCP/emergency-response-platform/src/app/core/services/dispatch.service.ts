import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { API_ORIGIN } from '../api.config';
export interface DispatchCase {incidentId:number; stage:string; capability:string; priority:string; locationId:number; duplicateOf?:number; revision:number}
export interface Slot {id:number; incidentId:number; capability:string; state:string; responderId?:number; version:number; expiresAt?:string}
export interface DispatchEvent {incident_id:number; state:string; actor:string; origin:string; reason:string; occurred_at:string; correlation_id:string}
export interface Detail {incident:DispatchCase; slots:Slot[]; events:DispatchEvent[]}
const labels:Record<string,string>={RECEIVED:'Report received',TRIAGE_PENDING:'Dispatcher reviewing',AWAITING_DISPATCH:'Awaiting dispatch',ASSIGNMENT_OFFERED:'Awaiting acknowledgement',DISPATCHED:'Responder accepted',EN_ROUTE:'Responder en route',ON_SCENE:'Responder on scene',TIMED_OUT:'Offer expired',DECLINED:'Offer declined',REVIEW_REQUIRED:'Dispatcher attention needed'};
export function stageLabel(value:string){return labels[value] || value.replaceAll('_',' ').toLowerCase();}
@Injectable({providedIn:'root'})
export class DispatchClient {
 private http=inject(HttpClient); private root=API_ORIGIN+'/responders';
 cases(){return this.http.get<DispatchCase[]>(this.root+'/dispatch/cases');}
 alerts(){return this.http.get<DispatchEvent[]>(this.root+'/dispatch/alerts');}
 detail(id:number){return this.http.get<Detail>(this.root+'/dispatch/cases/'+id);}
 command(id:number,cmd:object){return this.http.post<Detail>(this.root+'/dispatch/cases/'+id+'/actions',cmd);}
 offers(id:number){return this.http.get<Slot[]>(this.root+'/'+id+'/offers');}
 respond(id:number,s:Slot,action:string,reason:string){return this.http.post(this.root+'/'+id+'/offers/'+s.id,{action,reason,version:s.version});}
 position(id:number,p:object){return this.http.post(this.root+'/'+id+'/position',p);}
}
