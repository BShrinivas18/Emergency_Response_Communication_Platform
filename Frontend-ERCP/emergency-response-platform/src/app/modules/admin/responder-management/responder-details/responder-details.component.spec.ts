import { MatDialogRef, MAT_DIALOG_DATA } from '@angular/material/dialog';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ResponderDetailsComponent } from './responder-details.component';

describe('ResponderDetailsComponent', () => {
  let component: ResponderDetailsComponent;
  let fixture: ComponentFixture<ResponderDetailsComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [{provide: MatDialogRef, useValue: {close: jasmine.createSpy('close')}}, {provide: MAT_DIALOG_DATA, useValue: {incident: {incidentId: 42, incidentLocation: {address: 'Test library'}}}}],
      imports: [ResponderDetailsComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(ResponderDetailsComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
