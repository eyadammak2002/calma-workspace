import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { forkJoin } from 'rxjs';

import { SubscriptionManagerStats, SubscriptionPlan, SubscriptionPlanRequest, UserSubscription } from '../../models/subscription.models';
import { TYPE_SALLE_OPTIONS, TypeSalle } from '../../models/salle.models';
import { SubscriptionService } from '../../services/subscription.service';
import { PageHero } from '../../shared/page-hero/page-hero';
import { StatCard } from '../gerant-dashboard/stat-card/stat-card';

@Component({
  selector: 'app-gerant-abonnements',
  imports: [DatePipe, DecimalPipe, FormsModule, MatIconModule, PageHero, StatCard],
  templateUrl: './gerant-abonnements.html',
  styleUrl: './gerant-abonnements.scss',
})
export class GerantAbonnements {
  private readonly service = inject(SubscriptionService);
  protected readonly typeOptions = TYPE_SALLE_OPTIONS;
  protected readonly plans = signal<SubscriptionPlan[]>([]);
  protected readonly subscribers = signal<UserSubscription[]>([]);
  protected readonly stats = signal<SubscriptionManagerStats | null>(null);
  protected readonly dateDebut = signal(this.firstOfMonth());
  protected readonly dateFin = signal(this.today());
  protected readonly planFilter = signal<number | null>(null);
  protected readonly statusFilter = signal('');
  protected readonly statuses = [
    { value: 'EN_ATTENTE_PAIEMENT', label: 'En attente de paiement' },
    { value: 'ACTIF', label: 'Actif' },
    { value: 'EN_ATTENTE_RENOUVELLEMENT', label: 'Renouvellement à payer' },
    { value: 'PAIEMENT_ECHOUE', label: 'Paiement échoué' },
    { value: 'SUSPENDU', label: 'Suspendu' },
    { value: 'ANNULE', label: 'Annulé' },
    { value: 'EXPIRE', label: 'Expiré' },
  ] as const;
  protected readonly filteredSubscribers = computed(() => this.subscribers().filter((subscription) =>
    (this.planFilter() === null || subscription.planId === this.planFilter())
    && (!this.statusFilter() || subscription.status === this.statusFilter())));
  protected readonly loading = signal(true);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);
  protected readonly editingId = signal<number | null>(null);
  protected readonly archiveId = signal<number | null>(null);
  protected draft: SubscriptionPlanRequest = this.emptyDraft();

  constructor() {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    forkJoin({
      plans: this.service.plansManager(),
      subscribers: this.service.abonnes(),
      stats: this.service.statistiquesFiltrees(this.filters()),
    }).subscribe({
      next: (data) => {
        this.plans.set(data.plans);
        this.subscribers.set(data.subscribers);
        this.stats.set(data.stats);
        this.loading.set(false);
      },
      error: () => {
        this.error.set('Impossible de charger les données des abonnements.');
        this.loading.set(false);
      },
    });
  }

  protected appliquerFiltres(): void {
    this.error.set(null);
    this.service.statistiquesFiltrees(this.filters()).subscribe({
      next: (stats) => this.stats.set(stats),
      error: () => this.error.set('Impossible d’appliquer ces filtres. Vérifiez la période sélectionnée.'),
    });
  }

  protected edit(plan: SubscriptionPlan): void {
    this.editingId.set(plan.id);
    this.success.set(null);
    this.draft = {
      name: plan.name,
      description: plan.description,
      monthlyPrice: plan.monthlyPrice,
      currency: plan.currency,
      includedHours: plan.includedHours,
      discountPercentage: plan.discountPercentage,
      allowedRoomTypes: [...plan.allowedRoomTypes],
      maxReservations: plan.maxReservations,
      terms: plan.terms,
      active: plan.active,
    };
  }

  protected reset(): void {
    this.editingId.set(null);
    this.draft = this.emptyDraft();
    this.success.set(null);
  }

  protected toggleRoomType(type: TypeSalle, event: Event): void {
    const target = event.target;
    if (!(target instanceof HTMLInputElement)) return;
    const selected = new Set(this.draft.allowedRoomTypes);
    if (target.checked) selected.add(type);
    else selected.delete(type);
    this.draft = { ...this.draft, allowedRoomTypes: [...selected] };
  }

  protected hasRoomType(type: TypeSalle): boolean {
    return this.draft.allowedRoomTypes.includes(type);
  }

  protected save(): void {
    if (this.saving() || !this.draft.name.trim() || !this.draft.description.trim()
      || !this.draft.terms.trim() || this.draft.allowedRoomTypes.length === 0) {
      this.error.set('Complétez les champs obligatoires et sélectionnez au moins un type de salle.');
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    const request = { ...this.draft, name: this.draft.name.trim(), currency: this.draft.currency.trim().toUpperCase() };
    const operation = this.editingId()
      ? this.service.modifierPlan(this.editingId()!, request)
      : this.service.creerPlan(request);
    operation.subscribe({
      next: () => {
        this.saving.set(false);
        this.success.set(this.editingId() ? 'La formule a été mise à jour.' : 'La formule a été créée.');
        this.reset();
        this.load();
      },
      error: () => {
        this.saving.set(false);
        this.error.set('Enregistrement impossible. Vérifiez les données et le nom de la formule.');
      },
    });
  }

  protected archive(planId: number): void {
    this.service.archiverPlan(planId).subscribe({
      next: () => {
        this.archiveId.set(null);
        this.success.set('Formule archivée. Son historique est conservé.');
        this.load();
      },
      error: () => {
        this.archiveId.set(null);
        this.error.set('Cette formule ne peut pas être archivée tant qu’un abonnement actif ou en attente y est associé.');
      },
    });
  }

  protected statusLabel(status: UserSubscription['status']): string {
    return ({
      EN_ATTENTE_PAIEMENT: 'En attente de paiement',
      ACTIF: 'Actif',
      EN_ATTENTE_RENOUVELLEMENT: 'Renouvellement à payer',
      PAIEMENT_ECHOUE: 'Paiement échoué',
      SUSPENDU: 'Suspendu',
      ANNULE: 'Annulé',
      EXPIRE: 'Expiré',
    } as const)[status];
  }

  private emptyDraft(): SubscriptionPlanRequest {
    return {
      name: '',
      description: '',
      monthlyPrice: 0,
      currency: 'TND',
      includedHours: null,
      discountPercentage: 0,
      allowedRoomTypes: [this.typeOptions[0].value],
      maxReservations: null,
      terms: '',
      active: true,
    };
  }

  private filters(): { dateDebut: string; dateFin: string; planId: number | null; status: string } {
    return {
      dateDebut: this.dateDebut(),
      dateFin: this.dateFin(),
      planId: this.planFilter(),
      status: this.statusFilter(),
    };
  }

  private today(): string {
    return this.localDate(new Date());
  }

  private firstOfMonth(): string {
    const date = new Date();
    return this.localDate(new Date(date.getFullYear(), date.getMonth(), 1));
  }

  private localDate(date: Date): string {
    const month = String(date.getMonth() + 1).padStart(2, '0');
    const day = String(date.getDate()).padStart(2, '0');
    return `${date.getFullYear()}-${month}-${day}`;
  }
}
