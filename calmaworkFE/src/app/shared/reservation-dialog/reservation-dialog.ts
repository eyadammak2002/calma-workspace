import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { EMPTY, Subscription, catchError, distinctUntilChanged, map, merge, startWith, switchMap, tap } from 'rxjs';

import { ApiError } from '../../models/auth.models';
import { formatDuree, toMinutes } from '../../models/regle-reservation.models';
import {
  CreateReservationRequest,
  CreneauxValides,
  Reservation,
  ReservationCreated,
  ReservationPreview,
  TYPE_RESERVATION_OPTIONS,
  TypeReservation,
} from '../../models/reservation.models';
import { formatMontant } from '../../models/tarif.models';
import { Salle } from '../../models/salle.models';
import { ReservationService } from '../../services/reservation.service';
import { AuthService } from '../../services/auth.service';
import { SubscriptionService } from '../../services/subscription.service';
import { UserSubscription } from '../../models/subscription.models';
import { Alert } from '../alert/alert';

/**
 * Données d'ouverture. La salle est obligatoire ; date et heures pré-sélectionnent le créneau choisi dans les
 * résultats de recherche (US08) ou sur la fiche d'une salle (US07), s'il est toujours disponible.
 */
export interface ReservationDialogData {
  salle: Salle;
  date?: string;
  heureDebut?: string;
  heureFin?: string;
}

/** Début de créneau affiché : disponible ou non (non sélectionnable). */
interface DebutOption {
  heure: string;
  disponible: boolean;
}

type Validation = { etat: 'aucune' } | { etat: 'encours' } | { etat: 'ok'; message: string } | { etat: 'ko'; message: string };

/**
 * US09 + US13 : panneau de réservation. L'inscrit choisit date, type et participants ; seuls les créneaux
 * disponibles et conformes aux règles de la salle sont sélectionnables. Le créneau choisi est pré-validé par le
 * serveur, et « Confirmer » reste désactivé tant que ce n'est pas le cas.
 * Se ferme avec la réservation créée (ou undefined si l'utilisateur annule).
 */
@Component({
  selector: 'app-reservation-dialog',
  imports: [ReactiveFormsModule, MatDialogModule, MatFormFieldModule, MatInputModule, MatIconModule, MatProgressSpinnerModule, Alert, DecimalPipe],
  templateUrl: './reservation-dialog.html',
  styleUrl: './reservation-dialog.scss',
})
export class ReservationDialog {
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly reservationService = inject(ReservationService);
  private readonly dialogRef = inject<MatDialogRef<ReservationDialog, Reservation>>(MatDialogRef);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly data = inject<ReservationDialogData>(MAT_DIALOG_DATA);
  protected readonly auth = inject(AuthService);

  protected readonly salle = this.data.salle;
  /** Parent déjà lié à l'inscription : l'e-mail n'est plus demandé. */
  protected readonly parentLie = computed(() => !!this.auth.currentUser()?.emailParent);
  protected readonly isEleveSecondaire = computed(() => this.auth.currentUser()?.profil === 'ELEVE_SECONDAIRE');
  protected readonly nomEleve = computed(() => {
    const u = this.auth.currentUser();
    return [u?.prenom, u?.nom].filter(Boolean).join(' ');
  });
  protected readonly types = TYPE_RESERVATION_OPTIONS;
  /** Une salle d'une seule place ne peut pas accueillir de groupe. */
  protected readonly groupePossible = this.salle.capacite >= 2;
  protected readonly today = isoToday();

  protected readonly form = this.fb.group({
    date: [this.data.date && this.data.date >= this.today ? this.data.date : this.today, Validators.required],
    typeReservation: this.fb.control<TypeReservation>(this.typeParDefaut()),
    nombreParticipants: this.fb.control<number | null>(1),
    // US2 : obligatoire pour un élève du secondaire (mineur), ignoré sinon
    emailParent: this.fb.control(
      '',
      this.isEleveSecondaire() && !this.parentLie() ? [Validators.required, Validators.email, Validators.maxLength(150)] : [],
    ),
  });

  // Créneaux (US13)
  protected readonly creneaux = signal<CreneauxValides | null>(null);
  protected readonly creneauxLoading = signal(false);
  protected readonly creneauxError = signal<string | null>(null);
  protected readonly heureDebut = signal<string | null>(null);
  protected readonly heureFin = signal<string | null>(null);
  protected readonly validation = signal<Validation>({ etat: 'aucune' });

  protected readonly apercu = signal<ReservationPreview | null>(null);
  protected readonly apercuLoading = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errorMessages = signal<string[]>([]);
  protected readonly conflictMessage = signal<string | null>(null);
  protected readonly confirmation = signal<ReservationCreated | null>(null);

  protected readonly formatMontant = formatMontant;
  protected readonly formatDureeMin = formatDuree;

  /** « Ouvert de 08h00 à 20h00 • Durée max : 3 h • Battement entre séances : 15 min ». */
  protected readonly reglesResume = computed(() => {
    const r = this.creneaux()?.regles;
    return r
      ? `Ouvert de ${hFr(r.heureOuverture)} à ${hFr(r.heureFermeture)} • Durée max : ${formatDuree(r.dureeMaxMinutes)} • ` +
          `Battement entre séances : ${formatDuree(r.tempsBattementMinutes)}`
      : null;
  });

  /** Grille complète des débuts (calée sur l'ouverture) : ceux qui ne sont pas réservables sont désactivés. */
  protected readonly debuts = computed<DebutOption[]>(() => {
    const c = this.creneaux();
    if (!c) {
      return [];
    }
    const disponibles = new Set(c.creneaux.map((x) => x.heureDebut));
    const heures = new Set(disponibles);
    const ouverture = toMinutes(c.regles.heureOuverture)!;
    const fermeture = toMinutes(c.regles.heureFermeture)!;
    for (let m = ouverture; m + c.regles.pasMinutes <= fermeture; m += c.regles.pasMinutes) {
      heures.add(hhmm(m));
    }
    return [...heures].sort().map((heure) => ({ heure, disponible: disponibles.has(heure) }));
  });

  protected readonly fins = computed<string[]>(() => {
    const debut = this.heureDebut();
    return this.creneaux()?.creneaux.find((c) => c.heureDebut === debut)?.heuresFin ?? [];
  });

  protected readonly dureeChoisie = computed(() => {
    const d = toMinutes(this.heureDebut());
    const f = toMinutes(this.heureFin());
    return d !== null && f !== null ? formatDuree(f - d) : null;
  });

  protected readonly peutConfirmer = computed(() => this.validation().etat === 'ok' && !this.submitting());

  private validationSub?: Subscription;

  /** Abonnement actif de l'inscrit : sert à lui expliquer que la remise s'applique automatiquement. */
  protected readonly abonnement = signal<UserSubscription | null>(null);
  protected readonly abonnementCouvreSalle = computed(() =>
    !!this.abonnement()?.allowedRoomTypes.split(',').map((t) => t.trim()).includes(this.salle.type));

  constructor() {
    inject(SubscriptionService).mesAbonnements()
      .pipe(takeUntilDestroyed(this.destroyRef), catchError(() => EMPTY))
      .subscribe((list) => this.abonnement.set(
        list.find((s) => s.status === 'ACTIF' && !!s.currentPeriodEnd && new Date(s.currentPeriodEnd) > new Date()) ?? null));
    this.appliquerType(this.form.controls.typeReservation.value);
    this.form.controls.typeReservation.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((type) => this.appliquerType(type));

    // Recharge les créneaux à chaque changement de date ou de participants (la requête précédente est annulée)
    merge(
      this.form.controls.date.valueChanges,
      this.form.controls.typeReservation.valueChanges,
      this.form.controls.nombreParticipants.valueChanges,
    )
      .pipe(
        startWith(null),
        map(() => this.criteres()),
        distinctUntilChanged((a, b) => a?.date === b?.date && a?.participants === b?.participants),
        tap((criteres) => this.reinitialiserCreneaux(criteres !== null)),
        switchMap((criteres) =>
          criteres === null
            ? EMPTY
            : this.reservationService.creneauxValides(this.salle.id, criteres.date, criteres.participants).pipe(
                catchError((error: HttpErrorResponse) => {
                  this.creneauxLoading.set(false);
                  this.creneauxError.set(this.messageErreur(error, 'Impossible de charger les créneaux disponibles.'));
                  return EMPTY;
                }),
              ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((creneaux) => {
        this.creneauxLoading.set(false);
        this.creneaux.set(creneaux);
        this.preselectionner();
      });
  }

  protected isGroupe(): boolean {
    return this.form.controls.typeReservation.value === 'GROUPE';
  }

  protected choisirDebut(option: DebutOption): void {
    if (!option.disponible) {
      return;
    }
    this.heureDebut.set(option.heure);
    this.heureFin.set(null);
    this.validation.set({ etat: 'aucune' });
    this.conflictMessage.set(null);
  }

  /** Le choix de la fin déclenche la pré-validation serveur (disponibilité, capacité, durée max, battement). */
  protected choisirFin(fin: string): void {
    this.heureFin.set(fin);
    this.conflictMessage.set(null);
    this.errorMessages.set([]);
    const request = this.requete();
    if (!request) {
      return;
    }
    this.validationSub?.unsubscribe();
    this.validation.set({ etat: 'encours' });
    this.validationSub = this.reservationService.validateSlot(request).subscribe({
      next: (res) => this.validation.set({ etat: 'ok', message: res.message }),
      error: (error: HttpErrorResponse) =>
        this.validation.set({ etat: 'ko', message: this.messageErreur(error, 'Ce créneau ne peut pas être réservé.') }),
    });
  }

  /** US15 : appel au preview avant la confirmation définitive. */
  protected demanderApercu(): void {
    this.errorMessages.set([]);
    this.conflictMessage.set(null);
    const request = this.requete();
    if (this.form.invalid || !request || !this.peutConfirmer()) {
      this.form.markAllAsTouched();
      return;
    }
    this.apercuLoading.set(true);
    this.reservationService.preview(request).subscribe({
      next: (preview) => {
        this.apercuLoading.set(false);
        this.apercu.set(preview);
      },
      error: (error: HttpErrorResponse) => {
        this.apercuLoading.set(false);
        this.errorMessages.set([this.messageErreur(error, 'Impossible de calculer le récapitulatif.')]);
      },
    });
  }

  /** Retour au formulaire depuis l'écran de récapitulatif. */
  protected retournerAuFormulaire(): void {
    this.apercu.set(null);
  }

  protected onSubmit(): void {
    this.errorMessages.set([]);
    this.conflictMessage.set(null);
    const request = this.requete();
    if (!request || this.submitting()) {
      return;
    }
    this.submitting.set(true);
    this.reservationService.create(request).subscribe({
      next: (created) => {
        this.submitting.set(false);
        this.apercu.set(null);
        this.confirmation.set(created);
      },
      error: (error: HttpErrorResponse) => {
        this.apercu.set(null);
        this.onError(error);
      },
    });
  }

  protected close(): void {
    this.dialogRef.close(this.confirmation()?.reservation);
  }

  protected hasError(name: 'date' | 'nombreParticipants', error: string): boolean {
    return this.form.controls[name].hasError(error);
  }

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

  /** Date et participants à interroger, ou null tant qu'ils ne sont pas valides. */
  private criteres(): { date: string; participants: number } | null {
    const { date, nombreParticipants } = this.form.getRawValue();
    const participants = this.isGroupe() ? nombreParticipants : 1;
    if (!date || date < this.today || participants === null || this.form.controls.nombreParticipants.invalid) {
      return null;
    }
    return { date, participants };
  }

  private requete(): CreateReservationRequest | null {
    const criteres = this.criteres();
    const debut = this.heureDebut();
    const fin = this.heureFin();
    if (!criteres || !debut || !fin) {
      return null;
    }
    const req: CreateReservationRequest = {
      salleId: this.salle.id,
      date: criteres.date,
      heureDebut: debut,
      heureFin: fin,
      typeReservation: this.form.controls.typeReservation.value,
      nombreParticipants: criteres.participants,
    };
    const emailParent = this.form.controls.emailParent.value?.trim();
    if (this.isEleveSecondaire() && !this.parentLie() && emailParent) {
      req.emailParent = emailParent;
    }
    return req;
  }

  private reinitialiserCreneaux(chargement: boolean): void {
    this.validationSub?.unsubscribe();
    this.creneaux.set(null);
    this.creneauxError.set(null);
    this.creneauxLoading.set(chargement);
    this.heureDebut.set(null);
    this.heureFin.set(null);
    this.validation.set({ etat: 'aucune' });
  }

  /** Pré-sélection du créneau transmis à l'ouverture, seulement s'il est encore réservable. */
  private preselectionner(): void {
    const { heureDebut, heureFin } = this.data;
    const creneau = this.creneaux()?.creneaux.find((c) => c.heureDebut === heureDebut);
    if (creneau && this.heureDebut() === null) {
      this.heureDebut.set(creneau.heureDebut);
      if (heureFin && creneau.heuresFin.includes(heureFin)) {
        this.choisirFin(heureFin);
      }
    }
  }

  /** Individuelle : 1 participant, champ masqué. Groupe : obligatoire, entre 2 et la capacité. */
  private appliquerType(type: TypeReservation): void {
    const control = this.form.controls.nombreParticipants;
    if (type === 'GROUPE') {
      control.setValidators([Validators.required, Validators.min(2), Validators.max(this.salle.capacite)]);
      if (control.value === 1) {
        control.setValue(null, { emitEvent: false });
      }
    } else {
      control.clearValidators();
      control.setValue(1, { emitEvent: false });
    }
    control.updateValueAndValidity({ emitEvent: false });
  }

  private typeParDefaut(): TypeReservation {
    const individuel = this.salle.type === 'SALLE_INDIVIDUELLE' || this.salle.type === 'SALLE_REVISION';
    return individuel || this.salle.capacite < 2 ? 'INDIVIDUELLE' : 'GROUPE';
  }

  /** Message lisible d'une erreur API (fieldErrors en priorité). */
  private messageErreur(error: HttpErrorResponse, defaut: string): string {
    const body = error.error as Partial<ApiError> | null;
    if (error.status === 0) {
      return 'Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.';
    }
    const details = (body?.fieldErrors ?? []).map((fe) => fe.message);
    return details.length ? details.join(' ') : (body?.message ?? defaut);
  }

  private onError(error: HttpErrorResponse): void {
    this.submitting.set(false);
    if (error.status === 409) {
      // Pris entre-temps : on l'annonce et on rafraîchit les créneaux
      this.conflictMessage.set(this.messageErreur(error, 'Ce créneau n\'est plus disponible.'));
      this.rechargerCreneaux();
    } else if (error.status !== 401 && error.status !== 403) {
      this.errorMessages.set([this.messageErreur(error, 'Une erreur est survenue. Veuillez réessayer plus tard.')]);
    }
  }

  private rechargerCreneaux(): void {
    const criteres = this.criteres();
    if (!criteres) {
      return;
    }
    const conflit = this.conflictMessage();
    this.reinitialiserCreneaux(true);
    this.conflictMessage.set(conflit);
    this.reservationService
      .creneauxValides(this.salle.id, criteres.date, criteres.participants)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => {
          this.creneauxLoading.set(false);
          this.creneaux.set(c);
        },
        error: (e: HttpErrorResponse) => {
          this.creneauxLoading.set(false);
          this.creneauxError.set(this.messageErreur(e, 'Impossible de charger les créneaux disponibles.'));
        },
      });
  }
}

/** Date du jour au format « YYYY-MM-DD », en heure locale (et non UTC comme toISOString). */
function isoToday(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function hhmm(minutes: number): string {
  return `${String(Math.floor(minutes / 60)).padStart(2, '0')}:${String(minutes % 60).padStart(2, '0')}`;
}

/** « 08:00 » -> « 08h00 ». */
function hFr(heure: string): string {
  return heure.replace(':', 'h');
}
