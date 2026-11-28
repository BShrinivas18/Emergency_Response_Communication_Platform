import {ChangeDetectionStrategy, Component, OnInit, OnDestroy, inject} from '@angular/core';
import {CommonModule} from '@angular/common';
import {ActivatedRoute, RouterLink} from '@angular/router';
import {FormsModule} from '@angular/forms';
import {HttpClient} from '@angular/common/http';
import {firstValueFrom, forkJoin} from 'rxjs';
import {API_ORIGIN} from '../../../core/api.config';
import {AuthService} from '../../../core/services/auth.service';
import {ResponderService, ResponderDTO, ResponderStatus} from '../../../core/services/responder.service';
import {LocationService} from '../../../core/services/location.service';
import {DispatchClient,Slot,stageLabel,DispatchEvent} from '../../../core/services/dispatch.service';
import {Incident} from '../../../shared/models/incident.model';
@Component({selector:'app-responder-dashboard',imports:[FormsModule,CommonModule,RouterLink],templateUrl:'./dashboard.component.html',changeDetection:ChangeDetectionStrategy.Eager})
export class ResponderDashboardComponent implements OnInit,OnDestroy {
 auth=inject(AuthService);private api=inject(ResponderService);private dispatch=inject(DispatchClient);private route=inject(ActivatedRoute);private http=inject(HttpClient);private location=inject(LocationService);
 readonly preview=this.route.snapshot.paramMap.has('id');readonly id=Number(this.preview?this.route.snapshot.paramMap.get('id'):sessionStorage.getItem('responderId'));
 person?:ResponderDTO;slots:Slot[]=[];history:DispatchEvent[]=[];address='';reason='';message='';pending=false;private loading=false;private timer?:ReturnType<typeof setInterval>;label=stageLabel;
 ngOnInit(){if(this.id){void this.refresh();this.timer=setInterval(()=>void this.refresh(),5000);}}
 ngOnDestroy(){clearInterval(this.timer);}
 async refresh(){if(this.loading || this.pending || !this.id)return;this.loading=true;
  try{const d=await firstValueFrom(forkJoin({person:this.api.getResponderById(this.id),slots:this.dispatch.offers(this.id),history:this.http.get<DispatchEvent[]>(API_ORIGIN+'/responders/'+this.id+'/activity')}));
   this.person=d.person;this.slots=d.slots;this.history=d.history;this.address='';
   if(d.person.incidentId){const report=await firstValueFrom(this.http.get<Incident>(API_ORIGIN+'/incidents/'+d.person.incidentId));this.address=report.incidentLocation?.address || 'Device location';}
  }catch{this.message='Could not refresh the responder dashboard.';}finally{this.loading=false;}}
 async respond(s:Slot,action:string){if(this.pending || this.preview)return;this.pending=true;
  try{await firstValueFrom(this.dispatch.respond(this.id,s,action,this.reason));this.message='Response recorded.';this.reason='';}
  catch{this.message='Offer changed or expired. Review the current assignment.';}finally{this.pending=false;await this.refresh();}}
 async position(gps:boolean){if(this.preview || this.pending)return;this.pending=true;
  try{const point=gps?await this.location.getCurrentLocation():{};await firstValueFrom(this.dispatch.position(this.id,point));this.message='Response position confirmed.';}
  catch{this.message='Position could not be confirmed. Check the device permission or your response point.';}finally{this.pending=false;await this.refresh();}}
 async duty(){if(this.preview || this.pending || !this.person)return;this.pending=true;
  try{await firstValueFrom(this.api.updateStatus(this.id,this.person.status===ResponderStatus.AVAILABLE?ResponderStatus.OFF_DUTY:ResponderStatus.AVAILABLE));this.message='Duty status updated.';}
  catch{this.message='Duty change could not be confirmed.';}finally{this.pending=false;await this.refresh();}}
}
