import { DecimalPipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { ActivatedRoute } from '@angular/router';

import { ReservationAEncaisser } from '../../models/paiement.models';
import { NotificationService } from '../../services/notification.service';
import { PaiementService } from '../../services/paiement.service';
import {
  EncaisserDialog,
  EncaisserDialogData,
} from '../agent-paiement/encaisser-dialog/encaisser-dialog';

@Component({
  selector: 'app-paiement-reservations',
  imports: [MatIconModule, FormsModule, DecimalPipe],
  templateUrl: './paiement-reservations.html',
  styleUrl:    './paiement-reservations.scss',
})
export class PaiementReservations {
  private readonly svc           = inject(PaiementService);
  private readonly dialog        = inject(MatDialog);
  private readonly notifications = inject(NotificationService);

  protected readonly loading   = signal(true);
  protected readonly error     = signal<string | null>(null);
  protected readonly all       = signal<ReservationAEncaisser[]>([]);
  protected readonly recherche = signal(inject(ActivatedRoute).snapshot.queryParamMap.get('q') ?? '');
  protected readonly filterRetard = signal(false);

  protected readonly filtered = computed(() => {
    const q = this.recherche().toLowerCase();
    const retard = this.filterRetard();
    const now = new Date();
    return this.all().filter(r => {
      const matchQ = !q ||
        r.salleNom.toLowerCase().includes(q)      ||
        r.inscritNom.toLowerCase().includes(q)    ||
        r.inscritEmail.toLowerCase().includes(q);
      const matchRetard = !retard || (r.date && new Date(r.date) < now);
      return matchQ && matchRetard;
    });
  });

  protected readonly totalMontant = computed(() =>
    this.filtered().reduce((s, r) => s + (r.montantTotal ?? 0), 0),
  );

  protected readonly countRetard = computed(() => {
    const now = new Date();
    return this.all().filter(r => r.date && new Date(r.date) < now).length;
  });

  constructor() { this.load(); }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.svc.aEncaisser().subscribe({
      next: list => { this.all.set(list); this.loading.set(false); },
      error: ()  => { this.error.set('Impossible de charger les réservations.'); this.loading.set(false); },
    });
  }

  protected isEnRetard(r: ReservationAEncaisser): boolean {
    return !!r.date && new Date(r.date) < new Date();
  }

  protected encaisser(r: ReservationAEncaisser): void {
    const data: EncaisserDialogData = { reservation: r };
    this.dialog
      .open(EncaisserDialog, { data, width: '480px', maxWidth: '95vw', panelClass: 'drawer-panel' })
      .afterClosed()
      .subscribe(recu => {
        if (recu) {
          this.notifications.success(`Paiement enregistré — réf. ${recu.referenceRecu}`);
          this.all.update(list => list.filter(x => x.id !== recu.reservationId));
        }
      });
  }

  protected formatDate(d: string): string {
    return new Date(d).toLocaleDateString('fr-FR', {
      weekday: 'short', day: '2-digit', month: 'short', year: 'numeric',
    });
  }

  protected formatHeure(h: string): string {
    return h.substring(0, 5);
  }
}
