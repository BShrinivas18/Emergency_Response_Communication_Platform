import { Component, ChangeDetectionStrategy } from '@angular/core';
import { RouterModule } from '@angular/router';

@Component({
  selector: 'app-access-denied',
  imports: [RouterModule],
  templateUrl: './access-denied.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './access-denied.component.css'
})
export class AccessDeniedComponent {

}
