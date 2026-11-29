import { ChangeDetectionStrategy, Component, inject, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatDialog } from '@angular/material/dialog';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { API_ORIGIN } from '../../../core/api.config';
import { AuthService } from '../../../core/services/auth.service';
import { ResponderDTO } from '../../../core/services/responder.service';
import { ResponderFormComponent } from './responder-form/responder-form.component';

@Component({selector:'app-responder-management', imports:[FormsModule, RouterLink],
  templateUrl:'./responder-management.component.html', changeDetection:ChangeDetectionStrategy.Eager})
export class ResponderManagementComponent implements OnInit {
  private http = inject(HttpClient);
  private auth = inject(AuthService);
  private dialog = inject(MatDialog);
  crew: ResponderDTO[] = [];
  query = '';
  message = '';
  busy = false;
  selected?: ResponderDTO;
  confirmDelete = false;
  credential?: {username:string; password:string};

  ngOnInit() { void this.refresh(); }
  get filtered() { const q=this.query.trim().toLowerCase(); return this.crew.filter(r =>
    [r.name,r.stationLocation,r.type,r.loginName].join(' ').toLowerCase().includes(q)); }
  async refresh() {
    try { this.crew=await firstValueFrom(this.http.get<ResponderDTO[]>(API_ORIGIN+'/responders')); }
    catch { this.message='The responder directory could not be loaded.'; }
  }
  select(r:ResponderDTO) { this.selected=r; this.credential=undefined; this.confirmDelete=false; this.message=''; }
  edit(r?:ResponderDTO) {
    const ref=this.dialog.open(ResponderFormComponent,{data:r ?? null,width:'520px',maxWidth:'95vw',autoFocus:'dialog',delayFocusTrap:false});
    ref.afterClosed().subscribe(async saved=>{ if(saved){await this.refresh(); this.select(saved);} });
  }
  async account(action:'create'|'reset') {
    if(!this.selected || this.busy) return;
    const username=this.selected.loginName || this.selected.name;
    this.busy=true; this.credential=undefined; this.message='';
    try {
      if(action==='create') {
        const password=Array.from(crypto.getRandomValues(new Uint8Array(18)),n=>n.toString(16).padStart(2,'0')).join('');
        await firstValueFrom(this.auth.provisionResponder(username,password));
        this.credential={username,password};
      } else {
        this.credential=await firstValueFrom(this.http.post<{username:string;password:string}>(API_ORIGIN+'/staff/responder-password',{username}));
      }
    } catch(e:any) { this.message=e.status===409?'This login already exists. Use Reset password.':e.status===404?'Create a sign-in for this responder first.':'Account change could not be confirmed.'; }
    finally { this.busy=false; }
  }
  async archive() {
    if(!this.selected || this.busy) return;
    this.busy=true;
    try { await firstValueFrom(this.http.delete(API_ORIGIN+'/responders/'+this.selected.responderId));
      this.selected=undefined; this.credential=undefined; this.message='Responder archived.'; await this.refresh();
    } catch(e:any) { this.message=e.status===409?'Finish or release this assignment before archiving.':'Archive could not be confirmed.'; }
    finally { this.busy=false; this.confirmDelete=false; }
  }
}
