import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { EmergencyService } from '../../../core/services/emergency.service';

@Component({
  selector: 'app-incident-report',
  imports: [DatePipe],
  templateUrl: './incident-report.component.html',
  styleUrls: ['./incident-report.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager
})
export class IncidentReportComponent {
  readonly incident = inject(EmergencyService).getFormData();
}
