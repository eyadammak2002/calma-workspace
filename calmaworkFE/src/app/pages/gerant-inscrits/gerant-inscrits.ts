import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatTooltipModule } from '@angular/material/tooltip';

import { PROFIL_OPTIONS, Profil } from '../../models/auth.models';
import { Inscrit } from '../../models/inscrit.models';
import { ConfirmDialogService } from '../../services/confirm-dialog.service';
import { InscritAdminService } from '../../services/inscrit-admin.service';
import { NotificationService } from '../../services/notification.service';
import { Alert } from '../../shared/alert/alert';
import { PageHero } from '../../shared/page-hero/page-hero';
import { StatCard } from '../gerant-dashboard/stat-card/stat-card';
import { InscritFormDialog, InscritFormDialogData } from './inscrit-form-dialog/inscrit-form-dialog';

type StatutFiltre = 'TOUS' | 'ACTIF' | 'INACTIF';
type Tri = 'RECENT' | 'NOM_ASC' | 'NOM_DESC';

const PAGE_SIZE = 8;

const PROFIL_ICONS: Record<Profil, string> = {
  ETUDIANT: 'school',
  ELEVE_SECONDAIRE: 'backpack',
  DEVELOPPEUR: 'code',
  ENTREPRENEUR: 'rocket_launch',
};

/** Gestion des inscrits : liste par profil, recherche, modification, activation/désactivation et suppression. */
@Component({
  selector: 'app-gerant-inscrits',
  imports: [MatIconModule, MatTooltipModule, Alert, PageHero, StatCard],
  templateUrl: './gerant-inscrits.html',
  styleUrl: './gerant-inscrits.scss',
})
export class GerantInscrits {
  private readonly service = inject(InscritAdminService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly notifications = inject(NotificationService);
  private readonly dialog = inject(MatDialog);

  protected readonly profils = PROFIL_OPTIONS;

  /** null = chargement en cours. */
  protected readonly inscrits = signal<Inscrit[] | null>(null);
  protected readonly loadError = signal<string | null>(null);
  protected readonly busyIds = signal<number[]>([]);

  protected readonly query = signal('');
  protected readonly profilFilter = signal<Profil | 'TOUS'>('TOUS');
  protected readonly statutFilter = signal<StatutFiltre>('TOUS');
  protected readonly tri = signal<Tri>('RECENT');
  protected readonly page = signal(1);

  protected readonly stats = computed(() => {
    const list = this.inscrits() ?? [];
    const actifs = list.filter((i) => i.actif).length;
    return { total: list.length, actifs, inactifs: list.length - actifs };
  });

  /** Effectif de chaque profil (pour les onglets). */
  protected readonly counts = computed(() => {
    const list = this.inscrits() ?? [];
    const counts: Record<string, number> = { TOUS: list.length };
    for (const p of PROFIL_OPTIONS) {
      counts[p.value] = list.filter((i) => i.profil === p.value).length;
    }
    return counts;
  });

  protected readonly filtered = computed(() => {
    const q = normalize(this.query());
    const profil = this.profilFilter();
    const statut = this.statutFilter();
    const list = (this.inscrits() ?? []).filter(
      (i) =>
        (!q || normalize(`${i.prenom} ${i.nom} ${i.nom} ${i.prenom} ${i.email}`).includes(q)) &&
        (profil === 'TOUS' || i.profil === profil) &&
        (statut === 'TOUS' || (statut === 'ACTIF') === i.actif),
    );
    const byName = (a: Inscrit, b: Inscrit) => `${a.nom} ${a.prenom}`.localeCompare(`${b.nom} ${b.prenom}`, 'fr');
    switch (this.tri()) {
      case 'NOM_ASC':
        return [...list].sort(byName);
      case 'NOM_DESC':
        return [...list].sort((a, b) => byName(b, a));
      default:
        return [...list].sort((a, b) => b.dateCreation.localeCompare(a.dateCreation) || b.id - a.id);
    }
  });

  protected readonly pageCount = computed(() => Math.max(1, Math.ceil(this.filtered().length / PAGE_SIZE)));
  protected readonly paged = computed(() => {
    const p = Math.min(this.page(), this.pageCount());
    return this.filtered().slice((p - 1) * PAGE_SIZE, p * PAGE_SIZE);
  });
  protected readonly rangeLabel = computed(() => {
    const total = this.filtered().length;
    if (total === 0) return '';
    const p = Math.min(this.page(), this.pageCount());
    return `Affichage de ${(p - 1) * PAGE_SIZE + 1} à ${Math.min(p * PAGE_SIZE, total)} sur ${total} inscrit${total > 1 ? 's' : ''}`;
  });
  protected readonly pages = computed(() => Array.from({ length: this.pageCount() }, (_, i) => i + 1));
  protected readonly hasFilters = computed(
    () => !!this.query() || this.profilFilter() !== 'TOUS' || this.statutFilter() !== 'TOUS',
  );

  constructor() {
    this.load();
  }

  protected load(): void {
    this.loadError.set(null);
    this.inscrits.set(null);
    this.service.list().subscribe({
      next: (list) => this.inscrits.set(list),
      error: () => {
        this.inscrits.set([]);
        this.loadError.set('Impossible de charger la liste des inscrits.');
      },
    });
  }

  protected setQuery(v: string): void {
    this.query.set(v);
    this.page.set(1);
  }

  protected setProfil(v: Profil | 'TOUS'): void {
    this.profilFilter.set(v);
    this.page.set(1);
  }

  protected setStatut(v: string): void {
    this.statutFilter.set(v as StatutFiltre);
    this.page.set(1);
  }

  protected setTri(v: string): void {
    this.tri.set(v as Tri);
  }

  protected resetFilters(): void {
    this.query.set('');
    this.profilFilter.set('TOUS');
    this.statutFilter.set('TOUS');
    this.page.set(1);
  }

  protected goTo(p: number): void {
    this.page.set(Math.min(Math.max(1, p), this.pageCount()));
  }

  protected openForm(inscrit: Inscrit): void {
    this.dialog
      .open<InscritFormDialog, InscritFormDialogData, Inscrit>(InscritFormDialog, {
        data: { inscrit },
        panelClass: 'calma-drawer',
        position: { right: '0', top: '0' },
        height: '100dvh',
        width: 'min(100vw, 480px)',
        maxWidth: '100vw',
        autoFocus: '#nom',
      })
      .afterClosed()
      .subscribe((saved) => {
        if (saved) {
          this.notifications.success(`Les informations de ${saved.prenom} ${saved.nom} ont été mises à jour.`);
          this.load();
        }
      });
  }

  protected toggle(inscrit: Inscrit): void {
    if (inscrit.actif) {
      this.confirmDialog
        .confirm({
          title: 'Désactiver ce compte ?',
          message: `${inscrit.prenom} ${inscrit.nom} ne pourra plus se connecter tant que son compte est désactivé.`,
          confirmLabel: 'Désactiver',
          destructive: true,
        })
        .subscribe((ok) => ok && this.updateStatus(inscrit, false));
    } else {
      this.updateStatus(inscrit, true);
    }
  }

  protected remove(inscrit: Inscrit): void {
    this.confirmDialog
      .confirm({
        title: 'Supprimer cet inscrit ?',
        message: `Le compte de ${inscrit.prenom} ${inscrit.nom} sera supprimé définitivement. Si l'inscrit a des réservations ou un abonnement, désactivez-le plutôt.`,
        confirmLabel: 'Supprimer',
        destructive: true,
      })
      .subscribe((ok) => {
        if (!ok) return;
        this.busyIds.update((ids) => [...ids, inscrit.id]);
        this.service.delete(inscrit.id).subscribe({
          next: () => {
            this.busyIds.update((ids) => ids.filter((i) => i !== inscrit.id));
            this.inscrits.update((list) => (list ?? []).filter((i) => i.id !== inscrit.id));
            this.notifications.success(`Le compte de ${inscrit.prenom} ${inscrit.nom} a été supprimé.`);
          },
          error: (error: HttpErrorResponse) => {
            this.busyIds.update((ids) => ids.filter((i) => i !== inscrit.id));
            this.notifications.error(
              error.status === 409 && error.error?.message ? error.error.message : 'La suppression a échoué. Réessayez.',
            );
          },
        });
      });
  }

  protected profilLabel(profil: Profil | null): string {
    return PROFIL_OPTIONS.find((p) => p.value === profil)?.label ?? '—';
  }

  protected profilIcon(profil: Profil | null): string {
    return profil ? PROFIL_ICONS[profil] : 'person';
  }

  protected initials(i: Inscrit): string {
    return `${i.prenom.charAt(0)}${i.nom.charAt(0)}`.toUpperCase();
  }

  protected formatDate(iso: string): string {
    return new Date(iso).toLocaleDateString('fr-FR', { day: 'numeric', month: 'short', year: 'numeric' });
  }

  protected isBusy(id: number): boolean {
    return this.busyIds().includes(id);
  }

  private updateStatus(inscrit: Inscrit, actif: boolean): void {
    this.busyIds.update((ids) => [...ids, inscrit.id]);
    this.service.setActif(inscrit.id, actif).subscribe({
      next: (updated) => {
        this.busyIds.update((ids) => ids.filter((i) => i !== inscrit.id));
        this.inscrits.update((list) => (list ?? []).map((i) => (i.id === updated.id ? updated : i)));
        this.notifications.success(
          actif ? `Le compte de ${inscrit.prenom} ${inscrit.nom} est réactivé.` : `Le compte de ${inscrit.prenom} ${inscrit.nom} est désactivé.`,
        );
      },
      error: () => {
        this.busyIds.update((ids) => ids.filter((i) => i !== inscrit.id));
        this.notifications.error('La modification du compte a échoué. Réessayez.');
      },
    });
  }
}

function normalize(value: string): string {
  return value.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().trim();
}
