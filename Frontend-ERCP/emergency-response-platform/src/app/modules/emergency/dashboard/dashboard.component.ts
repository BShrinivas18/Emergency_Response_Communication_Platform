import { ChangeDetectionStrategy, Component } from '@angular/core';
import { IncidentReportComponent } from '../incident-report/incident-report.component';

@Component({
  selector: 'app-incident-dashboard',
  imports: [IncidentReportComponent],
  templateUrl: './dashboard.component.html',
  styleUrls: ['./dashboard.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager
})
export class DashboardComponent {}
