import { DatePipe, DecimalPipe, NgOptimizedImage } from '@angular/common';
import { Component, computed, inject, OnDestroy, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { interval, Subscription } from 'rxjs';

import { PaiementHistorique } from '../../models/paiement.models';
import { AuthService } from '../../services/auth.service';
import {
  ChartPoint,
  DashboardData,
  PaiementDashboardService,
} from '../../services/paiement-dashboard.service';

type Periode = 7 | 30 | 90;

@Component({
  selector: 'app-paiement-dashboard',
  imports: [MatIconModule, RouterLink, DatePipe, DecimalPipe, NgOptimizedImage],
  templateUrl: './paiement-dashboard.html',
  styleUrl:    './paiement-dashboard.scss',
})
export class PaiementDashboard implements OnDestroy {
  private readonly auth     = inject(AuthService);
  private readonly svc      = inject(PaiementDashboardService);

  protected readonly user   = this.auth.currentUser;
  protected readonly prenom = computed(() => this.user()?.prenom ?? this.user()?.nom ?? 'Utilisateur');

  // ── State ──────────────────────────────────────────────────────────────────
  protected readonly loading    = signal(true);
  protected readonly error      = signal<string | null>(null);
  protected readonly data       = signal<DashboardData | null>(null);
  protected readonly periode    = signal<Periode>(7);
  protected readonly lastUpdate = signal<string | null>(null);
  protected readonly modalTx    = signal<PaiementHistorique | null>(null);

  // ── KPI shortcuts ──────────────────────────────────────────────────────────
  protected readonly kpi    = computed(() => this.data()?.kpi);
  protected readonly txList = computed(() => this.data()?.transactions ?? []);
  protected readonly alertes = computed(() => this.data()?.alertes ?? []);
  protected readonly chartPts = computed(() => this.data()?.chartPoints ?? []);

  // ── Donut ──────────────────────────────────────────────────────────────────
  protected readonly donutPct = computed(() => {
    const k = this.kpi();
    if (!k) return 0;
    const total = k.paiementsConfirmes + k.paiementsEnAttente;
    return total > 0 ? Math.round((k.paiementsConfirmes / total) * 100) : 0;
  });
  private readonly CIRC = 251.3;
  protected readonly donutConfDash   = computed(() => {
    const p = this.donutPct() / 100;
    return `${p * this.CIRC} ${(1 - p) * this.CIRC}`;
  });
  protected readonly donutAttenteDash = computed(() => {
    const p = 1 - this.donutPct() / 100;
    return `${p * this.CIRC} ${(1 - p) * this.CIRC}`;
  });

  // ── Line chart SVG ─────────────────────────────────────────────────────────
  private readonly C = { OX: 48, OY: 10, W: 500, H: 160 } as const;

  protected readonly chartPath = computed(() => this.buildPath(this.chartPts(), 'montant'));
  protected readonly chartGoalPath = computed(() => this.buildPath(this.chartPts(), 'objectif'));
  protected readonly chartDots = computed(() => this.buildDots(this.chartPts(), 'montant'));
  protected readonly chartMaxY  = computed(() =>
    Math.max(...this.chartPts().map(p => Math.max(p.montant, p.objectif)), 1),
  );

  // ── Sparklines (mini courbes dans les KPI cards) ───────────────────────────
  protected readonly sparkPaiements    = this.staticSparkline([3200,4100,3800,5100,4700,5400,6200]);
  protected readonly sparkConfirmes    = this.staticSparkline([2800,3200,3600,4100,3900,4600,5100]);
  protected readonly sparkAttente      = this.staticSparkline([800,750,920,1100,980,1050,870]);
  protected readonly sparkReservations = this.staticSparkline([180,195,210,225,215,235,245]);

  // ── Auto-refresh ───────────────────────────────────────────────────────────
  private sub?: Subscription;

  constructor() {
    this.load();
    this.sub = interval(60_000).subscribe(() => this.load());
  }

  ngOnDestroy(): void { this.sub?.unsubscribe(); }

  // ── Methods ────────────────────────────────────────────────────────────────
  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.svc.load(this.periode()).subscribe({
      next: d => {
        this.data.set(d);
        this.loading.set(false);
        this.lastUpdate.set(new Date().toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' }));
      },
      error: () => {
        this.error.set('Impossible de charger les données.');
        this.loading.set(false);
      },
    });
  }

  protected setPeriode(p: Periode): void {
    this.periode.set(p);
    this.load();
  }

  protected openModal(tx: PaiementHistorique): void  { this.modalTx.set(tx); }
  protected closeModal(): void                        { this.modalTx.set(null); }

  protected formatRef(tx: PaiementHistorique): string {
    return `#R${String(tx.reservationId).padStart(8, '0')}`;
  }

  protected formatDate(d: string): string {
    return new Date(d).toLocaleDateString('fr-FR', {
      day: '2-digit', month: '2-digit', year: 'numeric',
    }) + ' – ' + new Date(d).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' });
  }

  protected initiales(inscritNom: string): string {
    const parts = inscritNom.trim().split(/\s+/);
    if (parts.length >= 2) return (parts[0][0] + parts[1][0]).toUpperCase();
    return inscritNom.substring(0, 2).toUpperCase();
  }

  // ── Private chart helpers ──────────────────────────────────────────────────
  private buildPath(pts: ChartPoint[], key: 'montant' | 'objectif'): string {
    if (!pts.length) return '';
    const { OX, OY, W, H } = this.C;
    const max  = Math.max(...pts.map(p => Math.max(p.montant, p.objectif)), 1);
    const step = pts.length > 1 ? W / (pts.length - 1) : 0;
    return pts.map((p, i) => {
      const x = OX + i * step;
      const y = OY + H - (p[key] / max) * H;
      return `${i === 0 ? 'M' : 'L'} ${x.toFixed(1)} ${y.toFixed(1)}`;
    }).join(' ');
  }

  private buildDots(pts: ChartPoint[], key: 'montant' | 'objectif') {
    const { OX, OY, W, H } = this.C;
    const max  = Math.max(...pts.map(p => Math.max(p.montant, p.objectif)), 1);
    const step = pts.length > 1 ? W / (pts.length - 1) : 0;
    return pts.map((p, i) => ({
      cx:  OX + i * step,
      cy:  OY + H - (p[key] / max) * H,
      val: p[key],
      lbl: p.label,
    }));
  }

  private staticSparkline(vals: number[]): string {
    const max  = Math.max(...vals);
    const W = 80, H = 28;
    const step = W / (vals.length - 1);
    return vals.map((v, i) => {
      const x = i * step;
      const y = H - (v / max) * H;
      return `${i === 0 ? 'M' : 'L'} ${x.toFixed(1)} ${y.toFixed(1)}`;
    }).join(' ');
  }
}
