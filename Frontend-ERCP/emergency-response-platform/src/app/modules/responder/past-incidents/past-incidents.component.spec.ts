import { ComponentFixture, TestBed } from '@angular/core/testing';

import { IncidentHistoryComponent } from './past-incidents.component';

describe('IncidentHistoryComponent', () => {
  let component: IncidentHistoryComponent;
  let fixture: ComponentFixture<IncidentHistoryComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [IncidentHistoryComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(IncidentHistoryComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
