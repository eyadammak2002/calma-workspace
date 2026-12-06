import { DecimalPipe, DatePipe, NgOptimizedImage } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';

import {
  AgentAbonnementStats,
  ModePaiementAbonnement,
  SubscriptionPayment,
} from '../../models/subscription.models';
import { AuthService } from '../../services/auth.service';
import { SubscriptionService } from '../../services/subscription.service';

const PAGE_SIZE = 8;

@Component({
  selector: 'app-paiement-abonnements',
  imports: [DatePipe, DecimalPipe, FormsModule, MatIconModule, NgOptimizedImage],
  templateUrl: './paiement-abonnements.html',
  styleUrl: './paiement-abonnements.scss',
})
export class PaiementAbonnements {
  private readonly service = inject(SubscriptionService);

  protected readonly payments = signal<SubscriptionPayment[]>([]);
  protected readonly historique = signal<SubscriptionPayment[]>([]);
  protected readonly stats = signal<AgentAbonnementStats | null>(null);
  protected readonly loading = signal(true);
  protected readonly busyId = signal<number | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);

  // Filtres de la liste en attente
  protected readonly search = signal('');
  protected readonly planFilter = signal('');
  // Historique
  protected readonly hSearch = signal('');
  protected readonly hPlan = signal('');
  protected readonly hStatus = signal('');
  protected readonly hFrom = signal('');
  protected readonly hTo = signal('');
  protected readonly page = signal(1);

  /** Panneau de détails et fenêtre de confirmation. */
  protected readonly detail = signal<SubscriptionPayment | null>(null);
  protected readonly confirming = signal<SubscriptionPayment | null>(null);
  protected readonly failing = signal<SubscriptionPayment | null>(null);
  protected method: ModePaiementAbonnement = 'ESPECES';

  protected readonly prenom = inject(AuthService).currentUser;

  protected readonly plans = computed(() =>
    [...new Set([...this.payments(), ...this.historique()].map((p) => p.planName))].sort());

  protected readonly pending = computed(() => {
    const q = this.search().trim().toLowerCase();
    return this.payments().filter((p) =>
      (!this.planFilter() || p.planName === this.planFilter()) &&
      (!q || p.inscritNom.toLowerCase().includes(q) || p.inscritEmail.toLowerCase().includes(q)));
  });

  protected readonly historyFiltered = computed(() => {
    const q = this.hSearch().trim().toLowerCase();
    const from = this.hFrom() ? new Date(this.hFrom() + 'T00:00:00').getTime() : null;
    const to = this.hTo() ? new Date(this.hTo() + 'T23:59:59').getTime() : null;
    return this.historique().filter((p) => {
      const t = new Date(p.paymentDate ?? p.createdAt).getTime();
      return (!this.hPlan() || p.planName === this.hPlan())
        && (!this.hStatus() || p.status === this.hStatus())
        && (from === null || t >= from) && (to === null || t <= to)
        && (!q || p.inscritNom.toLowerCase().includes(q) || p.inscritEmail.toLowerCase().includes(q));
    });
  });
  protected readonly pageCount = computed(() => Math.max(1, Math.ceil(this.historyFiltered().length / PAGE_SIZE)));
  protected readonly historyPage = computed(() =>
    this.historyFiltered().slice((this.page() - 1) * PAGE_SIZE, this.page() * PAGE_SIZE));

  constructor() {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.service.paiementsAConfirmer().subscribe({
      next: (payments) => {
        this.payments.set(payments);
        this.loading.set(false);
      },
      error: () => {
        this.error.set('Impossible de charger les paiements d’abonnement en attente.');
        this.loading.set(false);
      },
    });
    this.refreshSecondary();
  }

  private refreshSecondary(): void {
    this.service.agentStats().subscribe({ next: (s) => this.stats.set(s), error: () => this.stats.set(null) });
    this.service.agentHistorique().subscribe({
      next: (h) => this.historique.set(h),
      error: () => this.historique.set([]),
    });
  }

  protected initiales(nom: string): string {
    return nom.split(/\s+/).filter(Boolean).slice(0, 2).map((s) => s.charAt(0).toUpperCase()).join('') || '?';
  }

  protected modeLabel(m: ModePaiementAbonnement | null): string {
    return m === 'CARTE' ? 'Carte bancaire' : m === 'ESPECES' ? 'Espèces' : 'À définir à l’encaissement';
  }

  protected setPage(p: number): void {
    this.page.set(Math.min(Math.max(1, p), this.pageCount()));
  }

  protected resetPage(): void {
    this.page.set(1);
  }

  protected askConfirm(payment: SubscriptionPayment): void {
    this.method = 'ESPECES';
    this.confirming.set(payment);
  }

  protected confirm(): void {
    const payment = this.confirming();
    if (!payment) return;
    this.busyId.set(payment.id);
    this.error.set(null);
    this.success.set(null);
    this.service.confirmerPaiement(payment.id, this.method).subscribe({
      next: () => {
        this.payments.update((items) => items.filter((item) => item.id !== payment.id));
        this.busyId.set(null);
        this.confirming.set(null);
        this.detail.set(null);
        this.success.set(`Paiement de ${payment.inscritNom} confirmé. L’abonnement est maintenant actif.`);
        this.refreshSecondary();
      },
      error: () => {
        this.busyId.set(null);
        this.confirming.set(null);
        this.error.set(`Le paiement de ${payment.inscritNom} n’a pas pu être confirmé. Il a peut-être déjà été traité.`);
      },
    });
  }

  protected fail(): void {
    const payment = this.failing();
    if (!payment) return;
    this.busyId.set(payment.id);
    this.error.set(null);
    this.success.set(null);
    this.service.marquerEchec(payment.id).subscribe({
      next: () => {
        this.payments.update((items) => items.filter((item) => item.id !== payment.id));
        this.busyId.set(null);
        this.failing.set(null);
        this.detail.set(null);
        this.success.set(`Paiement de ${payment.inscritNom} marqué en échec; aucun nouvel avantage n’a été activé.`);
        this.refreshSecondary();
      },
      error: () => {
        this.busyId.set(null);
        this.failing.set(null);
        this.error.set(`Impossible d’enregistrer l’échec du paiement de ${payment.inscritNom}.`);
      },
    });
  }
}
