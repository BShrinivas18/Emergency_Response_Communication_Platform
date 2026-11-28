import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ResponderDashboardComponent } from './dashboard.component';

describe('ResponderDashboardComponent', () => {
  let component: ResponderDashboardComponent;
  let fixture: ComponentFixture<ResponderDashboardComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ResponderDashboardComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(ResponderDashboardComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
