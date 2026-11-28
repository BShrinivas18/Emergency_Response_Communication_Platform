import { Component, Input, Output, EventEmitter, OnInit, ChangeDetectionStrategy } from '@angular/core';
import { MatTableModule } from '@angular/material/table';
import { IncidentManagementService } from '../../../../core/services/incident-management.service';
import { LocationService, AddressCandidate } from '../../../../core/services/location.service';
import { firstValueFrom } from 'rxjs';
import { CommonModule } from '@angular/common';
import { MatButtonModule } from '@angular/material/button';

@Component({
  standalone: true,
  imports: [CommonModule, MatTableModule, MatButtonModule],
  selector: 'app-incident-table',
  templateUrl: './incident-table.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrls: ['./incident-table.component.css'],
})
export class IncidentTableComponent implements OnInit {
  @Input() status?: string;
  @Output() selectIncident = new EventEmitter<number>();

  incidents: any[] = [];
  message = '';
  editingId?: number;
  matches: AddressCandidate[] = [];
  pending = false;
  constructor(private incidentService: IncidentManagementService, private locations: LocationService) {}

  ngOnInit(): void { void this.refresh(); }

  private async refresh(): Promise<void> {
    try {
      const rows = await firstValueFrom(this.incidentService.getIncidents());
      this.incidents = rows.filter(row => this.status === 'active' ? ['NEW','IN_PROGRESS'].includes(row.status)
        : this.status === 'resolved' ? String(row.status) === 'RESOLVED' : true);
    } catch { this.message = 'Incidents could not be loaded.'; }
  }

  async search(id: number, address: string): Promise<void> {
    if (this.pending) return;
    this.pending = true;
    this.editingId = id;
    this.matches = [];
    try {
      this.matches = await firstValueFrom(this.locations.searchPlaces(address));
      this.message = this.matches.length ? 'Confirm the correct incident location.' : 'No verified place found. Check the address with the reporter.';
    } catch { this.message = 'Place search is unavailable.'; }
    finally { this.pending = false; }
  }

  async confirm(id: number, place: AddressCandidate): Promise<void> {
    if (this.pending) return;
    this.pending = true;
    try {
      await firstValueFrom(this.incidentService.confirmPlace(id, place.id));
      this.message = 'Location confirmed. Check responder assignment in the incident record.';
      this.matches = [];
      await this.refresh();
    } catch { this.message = 'Confirmation could not be verified. Refresh before trying again.'; }
    finally { this.pending = false; }
  }

  onViewLogs(incidentId: number): void {
    this.selectIncident.emit(incidentId);
  }
}

