import { Component, computed, inject, output, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { Router, RouterLink } from '@angular/router';

import { ROLE_LABELS } from '../../models/auth.models';
import { AuthService } from '../../services/auth.service';

/** Barre supérieure de l'espace agent de paiement. */
@Component({
  selector: 'app-paiement-topbar',
  imports: [MatIconModule, MatMenuModule, RouterLink],
  templateUrl: './paiement-topbar.html',
  styleUrl: './paiement-topbar.scss',
})
export class PaiementTopbar {
  private readonly auth = inject(AuthService);

  private readonly router = inject(Router);
  protected readonly query = signal('');

  readonly openMenu = output<void>();
  readonly logout   = output<void>();

  protected readonly user      = this.auth.currentUser;
  protected readonly notifCount = signal(0);

  protected search(event: Event): void {
    event.preventDefault();
    const q = this.query().trim();
    void this.router.navigate(['/paiement/reservations'], { queryParams: q ? { q } : {} });
  }

  protected readonly roleLabel = computed(() => {
    const role = this.user()?.role;
    return role ? ROLE_LABELS[role] : '';
  });

  protected readonly initial = computed(() =>
    ((this.user()?.prenom ?? this.user()?.nom ?? '?').trim().charAt(0)).toUpperCase(),
  );
}
