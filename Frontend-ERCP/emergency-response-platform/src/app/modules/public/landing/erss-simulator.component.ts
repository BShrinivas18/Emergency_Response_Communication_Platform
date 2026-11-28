import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, inject, ChangeDetectionStrategy } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { firstValueFrom, timeout } from 'rxjs';
import { API_ORIGIN } from '../../../core/api.config';
import { ErssHandoff } from '../../../shared/models/incident.model';

interface SimulatorReceipt {
  incidentId: number;
  erssHandoff: ErssHandoff;
}

@Component({
  selector: 'app-erss-simulator',
  standalone: true,
  imports: [MatButtonModule, RouterLink],
  templateUrl: './erss-simulator.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './erss-simulator.component.css'
})
export class ErssSimulatorComponent {
  private readonly http = inject(HttpClient);
  private requestId?: string;
  receipt?: SimulatorReceipt;
  pending = false;
  error = '';

  async submit(): Promise<void> {
    if (this.pending || this.receipt) return;
    this.pending = true;
    this.error = '';
    try {
      this.requestId ??= crypto.randomUUID();
      const receipt = await firstValueFrom(this.http.post<SimulatorReceipt>(`${API_ORIGIN}/incidents/erss-simulator`, {
        requestId: this.requestId,
        type: 'SOS_REQUEST',
        incidentLocation: { address: 'Training site, North Gate' }
      }).pipe(timeout(15000)));
      if (!Number.isInteger(receipt?.incidentId) || receipt.incidentId <= 0 || !receipt.erssHandoff) {
        throw new Error('Invalid simulator receipt');
      }
      this.receipt = receipt;
    } catch (error) {
      this.error = error instanceof HttpErrorResponse && [404, 405].includes(error.status)
        ? 'The simulator is disabled on this server.'
        : 'Receipt could not be confirmed. Retry to check the same report.';
    } finally {
      this.pending = false;
    }
  }

  reset(): void {
    this.requestId = undefined;
    this.receipt = undefined;
  }
}
