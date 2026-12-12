import { AsyncPipe, DatePipe } from '@angular/common';
import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';
import { API_ORIGIN } from '../../../core/api.config';

interface StageTotal { stage: string; label: string; description: string; count: number }
interface AuditEntry {
  id: number; incidentId: number; occurredAt: string; stage: string; state: string;
  previousState: string | null; actor: string; origin: string; reason: string;
  responderId: number | null; slotId: number | null; correlationId: string | null;
}
interface AuditPage { stages: StageTotal[]; events: AuditEntry[]; nextCursor: number | null }
interface Query { incidentId: number | null; stage: string; before: number | null }

const labels: Record<string, string> = {
  REPORT_FILED: 'Report filed', RECEIVED: 'Dispatch case opened', TRIAGE_PENDING: 'Awaiting triage',
  PLACE_VERIFIED: 'Written address verified', LOCATION_CONFIRMED: 'Location confirmed', AWAITING_DISPATCH: 'Awaiting dispatch',
  RESOURCE_REQUESTED: 'Resource requested', OFFERED: 'Offer sent to unit',
  ASSIGNMENT_OFFERED: 'Case awaiting acknowledgement', ACCEPTED: 'Unit accepted offer',
  DISPATCHED: 'Case dispatched', EN_ROUTE: 'En route', ON_SCENE: 'On scene',
  DONE: 'Resource slot completed', RESOLVED: 'Incident resolved', CLOSED: 'Incident closed',
  DECLINED: 'Offer declined', TIMED_OUT: 'Offer expired', RETRY_REQUESTED: 'New dispatch attempt requested',
  REVIEW_REQUIRED: 'Dispatcher review needed', DUPLICATE_LINKED: 'Duplicate linked', CANCELLED: 'Cancelled'
};

@Component({
  standalone: true,
  imports: [AsyncPipe, DatePipe, FormsModule],
  templateUrl: './audit.component.html',
  styleUrl: './audit.component.css'
})
export class AuditComponent {
  private readonly http = inject(HttpClient);
  private readonly query = new BehaviorSubject<Query>({ incidentId: null, stage: '', before: null });
  private previousPages: (number | null)[] = [];
  incidentInput: number | null = null;
  get current() { return this.query.value; }
  get canGoBack() { return this.previousPages.length > 0; }
  readonly view = this.query.pipe(switchMap(query => {
    let params = new HttpParams();
    if (query.incidentId !== null) params = params.set('incidentId', query.incidentId);
    if (query.stage) params = params.set('stage', query.stage);
    if (query.before !== null) params = params.set('before', query.before);
    return this.http.get<AuditPage>(API_ORIGIN + '/audit/events', { params }).pipe(
      map(page => ({ page, total: page.stages.reduce((sum, s) => sum + s.count, 0), error: '' })),
      catchError((error: HttpErrorResponse) => of({ page: null, total: 0,
        error: error.status === 403 ? 'Administrator access is required.' : 'Audit records could not be loaded.' })),
      startWith({ page: null, total: 0, error: '' })
    );
  }));

  label(value: string) { return labels[value] ?? value.replaceAll('_', ' ').toLowerCase(); }
  filter(incidentId: number | null, stage: string) {
    this.previousPages = [];
    this.incidentInput = incidentId;
    this.query.next({ incidentId, stage, before: null });
  }
  refresh() { this.filter(this.current.incidentId, this.current.stage); }
  older(cursor: number) {
    this.previousPages.push(this.current.before);
    this.query.next({ ...this.current, before: cursor });
  }
  newer() { this.query.next({ ...this.current, before: this.previousPages.pop() ?? null }); }
}
