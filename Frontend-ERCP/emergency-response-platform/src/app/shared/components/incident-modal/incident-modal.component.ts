import { Component, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ReactiveFormsModule, FormBuilder, Validators } from '@angular/forms';
import { MatDialogRef, MatDialogModule } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { finalize, firstValueFrom } from 'rxjs';
import { AddressCandidate } from '../../../core/services/location.service';

import { LocationService } from '../../../core/services/location.service';
import { EmergencyService } from '../../../core/services/emergency.service';
import { Incident, IncidentType } from '../../models/incident.model';

@Component({
  selector: 'app-incident-report-modal',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, MatDialogModule, MatButtonModule],
  templateUrl: './incident-modal.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrls: ['./incident-modal.component.css']
})
export class IncidentReportModalComponent {
  readonly types = Object.values(IncidentType).filter(type => type !== IncidentType.SOS_REQUEST);
  readonly incidentForm;
  private lastAttempt?: {payload: string; key: string};
  receipt?: Incident;
  locationPending = false;
  locationMessage = '';
  submissionError = '';
  submissionPending = false;

  constructor(
    private fb: FormBuilder,
    private locationService: LocationService,
    private emergencyService: EmergencyService,
    public dialogRef: MatDialogRef<IncidentReportModalComponent>
  ) {
    this.incidentForm = this.createForm();
  }

  ngOnInit(): void { void this.fillLocation(); }

  point?: {latitude: number; longitude: number};
  matches: AddressCandidate[] = [];
  searching = false;
  private revision = 0;
  locationTouched = false;

  private createForm() {
    return this.fb.group({
      type: this.fb.nonNullable.control<IncidentType | ''>('', Validators.required),
      address: this.fb.nonNullable.control('', Validators.maxLength(255)),
      victimName: this.fb.nonNullable.control('', Validators.maxLength(255)),
      victimContact: this.fb.nonNullable.control('', Validators.maxLength(255))
    });
  }

  addressEdited(): void {
    this.revision++;
    this.point = undefined;
    this.matches = [];
    this.locationMessage = '';
  }

  async findPlaces(): Promise<void> {
    const address = this.incidentForm.controls.address.value.trim();
    if (address.length < 3 || this.searching || this.submissionPending) return;
    const revision = ++this.revision;
    this.searching = true;
    this.matches = [];
    try {
      const matches = await firstValueFrom(this.locationService.searchPlaces(address));
      if (revision !== this.revision) return;
      this.matches = matches;
      this.locationMessage = matches.length ? 'Choose the matching place, or keep your typed address.'
        : 'No matching place in the directory. You can still submit the written address.';
    } catch {
      if (revision === this.revision) this.locationMessage = 'Place search is unavailable. You can still submit the written address.';
    } finally { this.searching = false; }
  }

  choosePlace(place: AddressCandidate): void {
    this.revision++;
    this.incidentForm.controls.address.setValue(place.address);
    this.point = {latitude: place.latitude, longitude: place.longitude};
    this.matches = [];
    this.locationMessage = 'Selected place: ' + place.address;
  }

  async fillLocation(): Promise<void> {
    if (this.locationPending || this.submissionPending) return;
    const revision = ++this.revision;
    this.locationPending = true;
    this.matches = [];
    try {
      const point = await this.locationService.getCurrentLocation();
      if (revision !== this.revision) return;
      this.point = {latitude: point.latitude, longitude: point.longitude};
      this.locationMessage = 'Using this device’s location at the scene.';
    } catch {
      if (revision === this.revision) this.locationMessage = 'Device location is unavailable. Enter an address or landmark.';
    } finally { this.locationPending = false; }
  }

  onSubmit(): void {
    if (this.submissionPending || this.receipt) return;
    this.incidentForm.markAllAsTouched();
    this.locationTouched = true;
    if (this.incidentForm.invalid) return;
    const {type, address, victimName, victimContact} = this.incidentForm.getRawValue();
    if (!type || (!this.point && !address.trim())) return;
    this.revision++;
    this.matches = [];

    this.submissionPending = true;
    this.dialogRef.disableClose = true;
    this.submissionError = '';
    this.incidentForm.disable();
    const location = {...this.point, address: address.trim() || undefined};
    const payload = JSON.stringify([type, location, victimName.trim(), victimContact.trim()]);
    if (this.lastAttempt?.payload !== payload) this.lastAttempt = {payload, key: crypto.randomUUID()};
    this.emergencyService.reportIncident({
      requestKey: this.lastAttempt.key, incidentId: 0, type, status: 'NEW', responderIds: [],
      incidentLocation: location, victimLocation: location,
      victimName: victimName.trim(), victimContact: victimContact.trim()
    }).pipe(finalize(() => {
      this.submissionPending = false;
      this.dialogRef.disableClose = false;
      if (!this.receipt) this.incidentForm.enable();
    })).subscribe({
      next: receipt => { this.receipt = receipt; },
      error: () => {
        this.submissionError = 'We could not confirm receipt. The report may have been saved. For urgent help in India, call 112.';
      }
    });
  }
}
