import { DecimalPipe } from '@angular/common';
import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { RouterLink } from '@angular/router';
import QRCode from 'qrcode';

import {
  MesReservations,
  Reservation,
  STATUT_PAIEMENT_LABELS,
  STATUT_RESERVATION_LABELS,
  peutAnnuler,
  peutModifier,
} from '../../models/reservation.models';
import { AuthService } from '../../services/auth.service';
import { ReservationService } from '../../services/reservation.service';
import { Alert } from '../../shared/alert/alert';
import { CancelReservationDialog } from '../../shared/cancel-reservation-dialog/cancel-reservation-dialog';
import { ModifierReservationDialog } from '../../shared/modifier-reservation-dialog/modifier-reservation-dialog';

type Onglet = 'aVenir' | 'passees';

/** US12 + US1 : réservations de l'inscrit connecté, en deux onglets « À venir » et « Passées ». */
@Component({
  selector: 'app-mes-reservations',
  imports: [MatIconModule, MatProgressSpinnerModule, RouterLink, Alert, DecimalPipe],
  templateUrl: './mes-reservations.html',
  styleUrl: './mes-reservations.scss',
})
export class MesReservationsPage {
  private readonly reservationService = inject(ReservationService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly dialog = inject(MatDialog);

  protected readonly statutLabels = STATUT_RESERVATION_LABELS;
  protected readonly paiementLabels = STATUT_PAIEMENT_LABELS;
  /** US2 : un élève du secondaire annule puis refait une demande (l'accord parental porte sur un créneau précis). */
  private readonly eleveSecondaire = inject(AuthService).currentUser()?.profil === 'ELEVE_SECONDAIRE';
  protected readonly peutModifier = (r: Reservation): boolean => !this.eleveSecondaire && peutModifier(r);
  protected readonly peutAnnuler = peutAnnuler;

  protected readonly data = signal<MesReservations | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly onglet = signal<Onglet>('aVenir');

  protected readonly liste = computed<Reservation[]>(() => this.data()?.[this.onglet()] ?? []);
  protected readonly nbAVenir = computed(() => this.data()?.aVenir.length ?? 0);
  protected readonly nbPassees = computed(() => this.data()?.passees.length ?? 0);
  protected readonly qrImages = signal<Record<number, string>>({});
  protected readonly qrErrors = signal<Record<number, string>>({});
  protected readonly qrVisible = signal<Record<number, boolean>>({});

  constructor() {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.loadError.set(false);
    this.reservationService
      .mesReservations()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (data) => {
          this.data.set(data);
          this.loading.set(false);
        },
        error: () => {
          this.loadError.set(true);
          this.loading.set(false);
        },
      });
  }

  protected select(onglet: Onglet): void {
    this.onglet.set(onglet);
  }

  /** US1 — Ouvre la confirmation d'annulation ; met à jour la liste si confirmé. */
  protected ouvrirAnnulation(r: Reservation): void {
    const ref = this.dialog.open(CancelReservationDialog, {
      data: { reservation: r },
      width: '500px',
      maxWidth: '95vw',
      panelClass: 'cw-dialog',
    });
    ref.afterClosed().subscribe((updated: Reservation | undefined) => {
      if (!updated) return;
      const data = this.data();
      if (!data) return;
      this.data.set({
        aVenir: data.aVenir.map((x) => (x.id === updated.id ? updated : x)),
        passees: data.passees,
      });
    });
  }

  /** US1 — Ouvre le formulaire de modification ; met à jour la liste si confirmé. */
  protected ouvrirModification(r: Reservation): void {
    const ref = this.dialog.open(ModifierReservationDialog, {
      data: { reservation: r },
      width: '640px',
      maxWidth: '95vw',
      panelClass: 'cw-dialog',
    });
    ref.afterClosed().subscribe((updated: Reservation | undefined) => {
      if (!updated) return;
      const data = this.data();
      if (!data) return;
      this.data.set({
        aVenir: data.aVenir.map((x) => (x.id === updated.id ? updated : x)),
        passees: data.passees,
      });
    });
  }

  /** Flèches gauche / droite entre les onglets (motif ARIA « tabs »). */
  protected onTabKeydown(event: KeyboardEvent): void {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') {
      return;
    }
    event.preventDefault();
    const next: Onglet = this.onglet() === 'aVenir' ? 'passees' : 'aVenir';
    this.onglet.set(next);
    (event.currentTarget as HTMLElement).parentElement?.querySelector<HTMLElement>(`#tab-${next}`)?.focus();
  }

  /** « 2030-03-15 » -> « Vendredi 15 mars 2030 » (date locale, sans décalage de fuseau). */
  protected formatDate(iso: string): string {
    const [y, m, d] = iso.split('-').map(Number);
    const label = new Date(y, m - 1, d).toLocaleDateString('fr-FR', {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
      year: 'numeric',
    });
    return label.charAt(0).toUpperCase() + label.slice(1);
  }

  /** « 2030-03-15 » -> « mars » (abrégé si long : « déc. »). */
  protected moisCourt(iso: string): string {
    const [y, m, d] = iso.split('-').map(Number);
    return new Date(y, m - 1, d).toLocaleDateString('fr-FR', { month: 'short' });
  }

  protected typeLabel(r: Reservation): string {
    return r.typeReservation === 'GROUPE' ? `Groupe · ${r.nombreParticipants} participants` : 'Individuelle';
  }

  protected async afficherQr(r: Reservation): Promise<void> {
    if (!r.qrCodeToken) return;
    this.qrVisible.update((visible) => ({ ...visible, [r.id]: true }));
    if (this.qrImages()[r.id]) return;
    try {
      const image = await QRCode.toDataURL(r.qrCodeToken, {
        width: 240,
        margin: 2,
        errorCorrectionLevel: 'M',
      });
      this.qrImages.update((images) => ({ ...images, [r.id]: image }));
      this.qrErrors.update((errors) => ({ ...errors, [r.id]: '' }));
    } catch {
      this.qrErrors.update((errors) => ({ ...errors, [r.id]: 'Impossible de générer votre QR Code. Réessayez.' }));
    }
  }

  protected masquerQr(reservationId: number): void {
    this.qrVisible.update((visible) => ({ ...visible, [reservationId]: false }));
  }
}
