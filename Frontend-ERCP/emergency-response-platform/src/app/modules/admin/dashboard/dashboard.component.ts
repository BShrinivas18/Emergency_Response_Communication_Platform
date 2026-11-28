import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { catchError, forkJoin, map, of, switchMap, timer } from 'rxjs';
import { AsyncPipe } from '@angular/common';
import { DispatchClient } from '../../../core/services/dispatch.service';
import { ResponderService } from '../../../core/services/responder.service';

@Component({
  standalone: true,
  selector: 'app-dashboard',
  imports: [RouterLink, AsyncPipe],
  templateUrl: './dashboard.component.html'
})
export class AdminDashboardComponent {
  private dispatch = inject(DispatchClient);
  private responders = inject(ResponderService);
  readonly overview = timer(0, 7000).pipe(
    switchMap(() => forkJoin({ cases: this.dispatch.cases(), crew: this.responders.getAvailableResponders() }).pipe(
      map(({cases, crew}) => ({
        available: crew.length,
        active: cases.filter(c => !['CLOSED', 'RESOLVED', 'CANCELLED'].includes(c.stage)).length,
        reviewing: cases.filter(c => c.stage === 'TRIAGE_PENDING').length,
        awaiting: cases.filter(c => c.stage === 'ASSIGNMENT_OFFERED').length
      })),
      catchError(() => of(null))
    ))
  );
}
