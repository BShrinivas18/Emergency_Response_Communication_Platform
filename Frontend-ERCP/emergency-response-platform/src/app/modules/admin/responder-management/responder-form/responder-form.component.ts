import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, Input, Output, EventEmitter, OnInit, ChangeDetectionStrategy } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatDialogRef } from '@angular/material/dialog';
import { finalize, of, switchMap, timeout } from 'rxjs';
import { ResponderService, ResponderDTO, ResponderStatus, ResponderType } from '../../../../core/services/responder.service';

@Component({
  selector: 'app-responder-form',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './responder-form.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrls: ['./responder-form.component.css']
})
export class ResponderFormComponent implements OnInit {
  @Input() responder?: ResponderDTO;
  @Output() submit = new EventEmitter<ResponderDTO>();

  name = '';
  stationLocation = '';
  qualifiedUntil = '';
  loginName = '';
  type = ResponderType.PARAMEDIC;
  latitude: number | null = null;
  longitude: number | null = null;
  saving = false;
  error = '';
  readonly RESPONDER_TYPES = Object.values(ResponderType);

  constructor(
    private dialogRef: MatDialogRef<ResponderFormComponent>,
    private responderService: ResponderService
  ) {}

  ngOnInit(): void {
    if (this.responder) {
      this.name = this.responder.name;
      this.loginName = this.responder.loginName || this.responder.name;
      this.qualifiedUntil = this.responder.qualifiedUntil || '';
      this.stationLocation = this.responder.stationLocation;
      this.type = this.responder.type;
    }
  }

  handleSubmit(): void {
    if (this.saving) return;
    this.error = '';
    const {latitude, longitude} = this;
    const hasCoordinates = latitude !== null || longitude !== null;
    if (hasCoordinates && (latitude === null || longitude === null || !Number.isFinite(latitude)
        || !Number.isFinite(longitude) || Math.abs(latitude) > 90 || Math.abs(longitude) > 180)) {
      this.error = 'Enter both a valid latitude and longitude.';
      return;
    }

    const profile: ResponderDTO = {
      responderId: this.responder?.responderId ?? 0,
      name: this.name.trim(), loginName: this.loginName.trim() || this.name.trim(), qualifiedUntil: this.qualifiedUntil || undefined,
      stationLocation: this.stationLocation,
      status: this.responder?.status ?? ResponderStatus.AVAILABLE,
      type: this.type,
      incidentId: this.responder?.incidentId ?? 0
    };
    this.saving = true;
    const location = latitude !== null && longitude !== null
      ? this.responderService.saveResponsePoint(latitude, longitude, this.stationLocation)
      : of(this.responder?.locationId);
    location.pipe(
      switchMap(locationId => {
        const payload = {...profile, locationId};
        return profile.responderId
          ? this.responderService.updateResponder(profile.responderId, payload)
          : this.responderService.createResponder(payload);
      }),
      timeout(15000),
      finalize(() => this.saving = false)
    ).subscribe({
      next: result => this.dialogRef.close(result),
      error: error => {
        this.error = error instanceof HttpErrorResponse && error.status === 409
          ? 'The responder status changed. Reopen the profile before saving.'
          : 'The profile could not be saved. Check the details and try again.';
      }
    });
  }

  cancel(): void {
    this.dialogRef.close();
  }
}
