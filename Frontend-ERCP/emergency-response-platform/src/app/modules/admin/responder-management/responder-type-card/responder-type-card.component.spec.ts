import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ResponderTypeCardsComponent } from './responder-type-card.component';

describe('ResponderTypeCardsComponent', () => {
  let component: ResponderTypeCardsComponent;
  let fixture: ComponentFixture<ResponderTypeCardsComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ResponderTypeCardsComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(ResponderTypeCardsComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
