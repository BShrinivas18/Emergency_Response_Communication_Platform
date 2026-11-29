import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, Inject, ChangeDetectionStrategy } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { finalize, of, switchMap, timeout } from 'rxjs';
import { ResponderService, ResponderDTO, ResponderStatus, ResponderType } from '../../../../core/services/responder.service';

@Component({
  selector: 'app-responder-form',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  templateUrl: './responder-form.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrls: ['./responder-form.component.css']
})
export class ResponderFormComponent {
  readonly types = Object.values(ResponderType);
  readonly form;
  saving = false;
  error = '';

  constructor(
    private dialogRef: MatDialogRef<ResponderFormComponent>,
    private responderService: ResponderService,
    @Inject(MAT_DIALOG_DATA) readonly responder: ResponderDTO | null
  ) {
    this.form = new FormGroup({
      name: new FormControl(responder?.name ?? '', {nonNullable:true, validators:[Validators.required, Validators.maxLength(255)]}),
      loginName: new FormControl(responder?.loginName ?? responder?.name ?? '', {nonNullable:true, validators:Validators.maxLength(100)}),
      stationLocation: new FormControl(responder?.stationLocation ?? '', {nonNullable:true, validators:[Validators.required, Validators.maxLength(255)]}),
      type: new FormControl(responder?.type ?? ResponderType.PARAMEDIC, {nonNullable:true}),
      qualifiedUntil: new FormControl(responder?.qualifiedUntil ?? '', {nonNullable:true}),
      latitude: new FormControl<number | null>(null),
      longitude: new FormControl<number | null>(null)
    });
  }

  handleSubmit(): void {
    if (this.saving) return;
    this.form.markAllAsTouched();
    this.error = '';
    const {name,loginName,stationLocation,type,qualifiedUntil,latitude,longitude} = this.form.getRawValue();
    if (this.form.invalid || !name.trim() || !stationLocation.trim()) {
      this.error = 'Enter a responder name and station, and check the field lengths.';
      return;
    }
    const hasCoordinates = latitude !== null || longitude !== null;
    if (hasCoordinates && (latitude === null || longitude === null || !Number.isFinite(latitude)
        || !Number.isFinite(longitude) || Math.abs(latitude) > 90 || Math.abs(longitude) > 180)) {
      this.error = 'Enter both a valid latitude and longitude.';
      return;
    }

    const profile: ResponderDTO = {
      responderId: this.responder?.responderId ?? 0,
      name: name.trim(), loginName: loginName.trim() || name.trim(), qualifiedUntil: qualifiedUntil || undefined,
      stationLocation: stationLocation.trim(),
      status: this.responder?.status ?? ResponderStatus.AVAILABLE,
      type,
      incidentId: this.responder?.incidentId ?? 0
    };
    this.saving = true;
    const location = latitude !== null && longitude !== null
      ? this.responderService.saveResponsePoint(latitude, longitude, stationLocation.trim())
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
