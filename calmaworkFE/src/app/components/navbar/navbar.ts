import { Component, Input, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { fromEvent, merge, timer } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { MatToolbarModule } from '@angular/material/toolbar';
import { Router, RouterLink, RouterLinkActive } from '@angular/router';

import { PROFIL_OPTIONS, ROLE_LABELS } from '../../models/auth.models';
import { Reservation } from '../../models/reservation.models';
import { AuthService } from '../../services/auth.service';
import { NotificationItem } from '../../models/notification.models';
import { NotificationApiService } from '../../services/notification-api.service';
import { Logo } from '../../shared/logo/logo';
import { NAV_ITEMS } from './nav-items';

export interface NavNotification {
  icon: string;
  message: string;
  detail: string;
}

/** Rappel affiché si la réservation commence dans moins de 48 h. */
const RAPPEL_MS = 48 * 3600 * 1000;

@Component({
  selector: 'app-navbar',
  imports: [Logo, RouterLink, RouterLinkActive, MatToolbarModule, MatButtonModule, MatIconModule, MatMenuModule],
  templateUrl: './navbar.html',
  styleUrl: './navbar.scss',
})
export class Navbar {
  private readonly authService = inject(AuthService);
  private readonly notificationService = inject(NotificationApiService);
  private readonly router = inject(Router);

  protected readonly isAuthenticated = this.authService.isAuthenticated;
  protected readonly user = this.authService.currentUser;
  @Input() showNavigation = true;
  /** Menu propre à un espace (ex. inscrit) : affiché dans la barre du haut à la place du menu par rôle. */
  @Input() links: { label: string; route: string; icon: string }[] = [];

  /** Liens visibles pour le rôle de l'utilisateur connecté. */
  protected readonly items = computed(() => {
    const role = this.user()?.role;
    const profil = this.user()?.profil;
    return NAV_ITEMS.filter(
      (item) =>
        (!item.roles || (role !== undefined && item.roles.includes(role))) &&
        (!item.profils || (profil != null && item.profils.includes(profil))),
    );
  });

  /** Prénom (ou nom pour une session ouverte avant l'ajout du prénom). */
  protected readonly displayName = computed(() => this.user()?.prenom || this.user()?.nom || '');

  protected readonly initials = computed(() => {
    const u = this.user();
    const letters = [u?.prenom, u?.nom].filter(Boolean).map((s) => s!.trim().charAt(0).toUpperCase());
    return letters.join('').slice(0, 2) || '?';
  });

  /** Inscrit : son profil (Étudiant, Développeur…) ; sinon son rôle. */
  protected readonly roleLabel = computed(() => {
    const u = this.user();
    if (!u) {
      return '';
    }
    if (u.role === 'INSCRIT' && u.profil) {
      return PROFIL_OPTIONS.find((p) => p.value === u.profil)?.label ?? ROLE_LABELS[u.role];
    }
    return ROLE_LABELS[u.role];
  });

  protected readonly isInscrit = computed(() => this.user()?.role === 'INSCRIT');

  /** null : pas encore chargées (chargement à l'ouverture du menu). */
  protected readonly notifications = signal<NotificationItem[] | null>(null);
  protected readonly notificationsError = signal(false);
  protected readonly unreadCount = signal(0);

  private menuOpen = false;

  constructor() {
    // Quasi temps réel : interrogation régulière du compteur + rafraîchissement au retour sur l'onglet.
    merge(timer(0, 10_000), fromEvent(document, 'visibilitychange'), fromEvent(window, 'focus'))
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        if (this.isInscrit() && !this.menuOpen && !document.hidden) this.refreshUnreadCount();
      });
  }

  protected onMenuClosed(): void {
    this.menuOpen = false;
    this.refreshUnreadCount();
  }

  /** Charge l'historique persistant de l'utilisateur et le compteur non lu. */
  protected loadNotifications(): void {
    this.menuOpen = true;
    this.notificationsError.set(false);
    this.notificationService.inbox().subscribe({
      next: (notifications) => {
        // Les notifications gardent leur état « non lue » à l'affichage ; le compteur disparaît dès l'ouverture
        // et elles passent à « lue » côté serveur (elles apparaîtront lues à la prochaine ouverture).
        this.notifications.set(notifications);
        if (notifications.some((n) => !n.read) || this.unreadCount() > 0) {
          this.unreadCount.set(0);
          this.notificationService.markAllRead().subscribe({
            error: () => this.refreshUnreadCount(),
          });
        }
      },
      error: () => {
        this.notifications.set([]);
        this.notificationsError.set(true);
      },
    });
  }

  protected openNotification(notification: NotificationItem): void {
    if (!notification.read) {
      this.notificationService.markRead(notification.id).subscribe({
        next: () => {
          notification.read = true;
          this.unreadCount.update((count) => Math.max(0, count - 1));
        },
        error: () => this.notificationsError.set(true),
      });
    }
    if (notification.reservationId !== null) {
      void this.router.navigate(['/mes-reservations'], {
        fragment: `reservation-${notification.reservationId}`,
      });
    }
  }

  protected notificationIcon(type: string): string {
    if (type.includes('CANCELLED')) return 'event_busy';
    if (type.includes('REMINDER')) return 'alarm';
    if (type.includes('MODIFIED')) return 'edit_calendar';
    return 'event_available';
  }

  protected logout(): void {
    this.authService.logout().subscribe(() => void this.router.navigate(['/login']));
  }

  private refreshUnreadCount(): void {
    this.notificationService.unreadCount().subscribe({
      next: (count) => {
        if (!this.menuOpen) this.unreadCount.set(count);
      },
      error: () => {
        /* échec silencieux : le prochain cycle réessaiera */
      },
    });
  }
}

export function buildNotifications(aVenir: Reservation[], now: number): NavNotification[] {
  const notifications: NavNotification[] = [];
  for (const r of aVenir) {
    const debut = toDate(r.date, r.heureDebut).getTime();
    if (debut - now <= RAPPEL_MS) {
      notifications.push({
        icon: 'alarm',
        message: `${r.salleNom} ${jourRelatif(r.date, now)} à ${r.heureDebut}`,
        detail: 'Votre réservation approche.',
      });
    }
  }
  for (const r of aVenir) {
    if (r.statutPaiement === 'EN_ATTENTE') {
      notifications.push({
        icon: 'payments',
        message: `Paiement en attente · ${r.salleNom}`,
        detail: `Réservation du ${toDate(r.date, r.heureDebut).toLocaleDateString('fr-FR', { day: 'numeric', month: 'long' })}.`,
      });
    }
  }
  return notifications.slice(0, 5);
}

function toDate(date: string, heure: string): Date {
  const [y, m, d] = date.split('-').map(Number);
  const [h, min] = heure.split(':').map(Number);
  return new Date(y, m - 1, d, h, min);
}

function jourRelatif(date: string, now: number): string {
  const today = new Date(now);
  const [y, m, d] = date.split('-').map(Number);
  const diff = Math.round((new Date(y, m - 1, d).getTime() - new Date(today.getFullYear(), today.getMonth(), today.getDate()).getTime()) / 86_400_000);
  return diff === 0 ? 'aujourd\'hui' : diff === 1 ? 'demain' : `le ${d}/${String(m).padStart(2, '0')}`;
}
