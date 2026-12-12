import { Component, ChangeDetectionStrategy } from '@angular/core';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { IncidentReportModalComponent } from '../../../shared/components/incident-modal/incident-modal.component';
import { LocationService } from '../../../core/services/location.service';
import { EmergencyService } from '../../../core/services/emergency.service';
import { IncidentType } from '../../../shared/models/incident.model';
import { SOSAlertConfirmationComponent } from '../../../shared/components/sos-alert-modal/sos-alert-modal.component';

@Component({
  selector: 'app-landing',
  standalone: true,
  imports: [MatDialogModule, RouterLink],
  templateUrl: './landing.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrls: ['./landing.component.css']
})
export class LandingComponent {
  private retry?: {key: string; coordinates: {latitude: number; longitude: number}};
  submissionPending = false;
  submissionError = '';

  constructor(
    private dialog: MatDialog,
    private locationService: LocationService,
    private emergencyService: EmergencyService
  ) {}

  get retryingSOS(): boolean { return !!this.retry; }

  openIncidentReportModal(): void {
    this.dialog.open(IncidentReportModalComponent, {width: '560px', maxWidth: '94vw'});
  }

  async sendSOSAlert(): Promise<void> {
    if (this.submissionPending) return;
    this.submissionPending = true;
    this.submissionError = '';
    try {
      if (!this.retry) {
        const {latitude, longitude} = await this.locationService.getCurrentLocation();
        this.retry = {key: crypto.randomUUID(), coordinates: {latitude, longitude}};
      }
      const {key, coordinates} = this.retry;
      try {
        const receipt = await firstValueFrom(this.emergencyService.reportIncident({
          requestKey: key, incidentId: 0, type: IncidentType.SOS_REQUEST, status: 'NEW', responderIds: [],
          incidentLocation: coordinates, victimLocation: coordinates, victimName: '', victimContact: ''
        }));
        this.retry = undefined;
        this.dialog.open(SOSAlertConfirmationComponent, {data: {incident: receipt}});
      } catch {
        this.submissionError = 'SOS receipt was not confirmed. Retry this SOS to check the original report. For urgent help in India, call 112.';
      }
    } catch {
      this.submissionError = 'Device location is unavailable, so no report sent. Enter an address in Report an incident or call 112 in India.';
    } finally {
      this.submissionPending = false;
    }
  }
}
