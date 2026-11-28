import { MatDialogRef, MAT_DIALOG_DATA } from '@angular/material/dialog';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { IncidentSubmissionConfirmationComponent } from './incident-submission-confirmation.component';

describe('IncidentSubmissionConfirmationComponent', () => {
  let component: IncidentSubmissionConfirmationComponent;
  let fixture: ComponentFixture<IncidentSubmissionConfirmationComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [{provide: MatDialogRef, useValue: {close: jasmine.createSpy('close')}}, {provide: MAT_DIALOG_DATA, useValue: {incident: {incidentId: 42, incidentLocation: {address: 'Test library'}}}}],
      imports: [IncidentSubmissionConfirmationComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(IncidentSubmissionConfirmationComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
