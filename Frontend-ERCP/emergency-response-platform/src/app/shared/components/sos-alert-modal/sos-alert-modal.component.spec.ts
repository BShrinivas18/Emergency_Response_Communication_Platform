import { MatDialogRef, MAT_DIALOG_DATA } from '@angular/material/dialog';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { SOSAlertConfirmationComponent } from './sos-alert-modal.component';

describe('SOSAlertConfirmationComponent', () => {
  let component: SOSAlertConfirmationComponent;
  let fixture: ComponentFixture<SOSAlertConfirmationComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [{provide: MatDialogRef, useValue: {close: jasmine.createSpy('close')}}, {provide: MAT_DIALOG_DATA, useValue: {incident: {incidentId: 42, incidentLocation: {address: 'Test library'}}}}],
      imports: [SOSAlertConfirmationComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(SOSAlertConfirmationComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
