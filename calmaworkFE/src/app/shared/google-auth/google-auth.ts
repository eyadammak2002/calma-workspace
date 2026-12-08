import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, effect, inject, signal, viewChild } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { ActivatedRoute, Router } from '@angular/router';

import { ApiError, PROFIL_OPTIONS, Profil } from '../../models/auth.models';
import { AuthService } from '../../services/auth.service';
import { Alert } from '../alert/alert';

declare const google: any; // Google Identity Services (script chargé à la demande)

/**
 * « Continuer avec Google » : connecte un compte existant ; pour un nouveau compte, demande d'abord le profil
 * (obligatoire) — et l'e-mail d'un parent pour un élève du secondaire — avant de créer le compte.
 * Masqué si le serveur n'a pas de client ID Google configuré.
 */
@Component({
  selector: 'app-google-auth',
  imports: [MatIconModule, MatProgressSpinnerModule, Alert],
  templateUrl: './google-auth.html',
  styleUrl: './google-auth.scss',
})
export class GoogleAuth {
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly enabled = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errorMessage = signal<string | null>(null);
  /** Jeton Google en attente : le compte n'existe pas encore, on demande le profil. */
  protected readonly pendingCredential = signal<string | null>(null);
  protected readonly selectedProfil = signal<Profil | null>(null);
  protected readonly emailParent = signal('');
  protected readonly profilError = signal<string | null>(null);
  protected readonly parentError = signal<string | null>(null);

  protected readonly profils = [...PROFIL_OPTIONS].sort(
    (a, b) => Number(b.value === 'ELEVE_SECONDAIRE') - Number(a.value === 'ELEVE_SECONDAIRE'),
  );
  protected readonly profilIcons: Record<Profil, string> = {
    ETUDIANT: 'account_balance',
    ELEVE_SECONDAIRE: 'school',
    DEVELOPPEUR: 'code',
    ENTREPRENEUR: 'business_center',
  };

  private readonly host = viewChild<ElementRef<HTMLElement>>('googleBtn');
  private clientId = '';
  private rendered = false;

  constructor() {
    this.authService.googleClientId().subscribe((id) => {
      this.clientId = id;
      this.enabled.set(id !== '');
    });
    effect(() => {
      const host = this.host();
      if (host && this.clientId && !this.rendered) {
        this.rendered = true;
        this.loadScript().then(() => this.renderButton(host.nativeElement)).catch(() =>
          this.errorMessage.set('Impossible de charger la connexion Google. Réessayez plus tard.'));
      }
    });
  }

  protected choose(profil: Profil): void {
    this.selectedProfil.set(profil);
    this.profilError.set(null);
  }

  protected setParentEmail(event: Event): void {
    this.emailParent.set((event.target as HTMLInputElement).value);
    this.parentError.set(null);
  }

  protected cancel(): void {
    this.pendingCredential.set(null);
    this.selectedProfil.set(null);
    this.emailParent.set('');
    this.errorMessage.set(null);
    this.profilError.set(null);
    this.parentError.set(null);
  }

  /** Étape 2 : profil choisi, on crée le compte avec le jeton Google déjà reçu. */
  protected confirm(): void {
    const profil = this.selectedProfil();
    const credential = this.pendingCredential();
    if (!credential) return;
    if (!profil) {
      this.profilError.set('Veuillez choisir un profil.');
      return;
    }
    const parent = this.emailParent().trim();
    if (profil === 'ELEVE_SECONDAIRE' && !parent) {
      this.parentError.set('L\'e-mail du parent est obligatoire.');
      return;
    }
    this.send(credential, profil, profil === 'ELEVE_SECONDAIRE' ? parent : undefined);
  }

  private onCredential(credential: string): void {
    this.errorMessage.set(null);
    this.send(credential);
  }

  private send(credential: string, profil?: Profil, emailParent?: string): void {
    this.submitting.set(true);
    this.authService.loginWithGoogle({ credential, profil, emailParent }).subscribe({
      next: () => {
        this.submitting.set(false);
        void this.router.navigateByUrl(this.targetUrl());
      },
      error: (error: HttpErrorResponse) => this.onError(error, credential, profil !== undefined),
    });
  }

  private onError(error: HttpErrorResponse, credential: string, profilEnvoye: boolean): void {
    this.submitting.set(false);
    const body = error.error as Partial<ApiError> | null;
    const fields = body?.fieldErrors ?? [];
    if (error.status === 400 && fields.some((f) => f.field === 'profil') && !profilEnvoye) {
      // Premier passage avec Google : nouveau compte, il faut choisir le profil
      this.pendingCredential.set(credential);
      return;
    }
    const parent = fields.find((f) => f.field === 'emailParent');
    if (parent) {
      this.parentError.set(parent.message);
      return;
    }
    if (error.status === 0) {
      this.errorMessage.set('Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.');
    } else if (error.status === 401 || error.status === 400 || error.status === 409) {
      this.errorMessage.set(body?.message ?? 'Connexion Google refusée.');
    } else {
      this.errorMessage.set('Une erreur est survenue. Veuillez réessayer plus tard.');
    }
  }

  private targetUrl(): string {
    const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl');
    if (returnUrl && returnUrl.startsWith('/') && !returnUrl.startsWith('//')) return returnUrl;
    return this.authService.currentUser()?.role === 'PARENT' ? '/parent/dashboard' : '/accueil';
  }

  private loadScript(): Promise<void> {
    return new Promise<void>((resolve, reject) => {
      if (typeof google !== 'undefined' && google.accounts) {
        resolve();
        return;
      }
      const script = document.createElement('script');
      script.src = 'https://accounts.google.com/gsi/client';
      script.async = true;
      script.onload = () => resolve();
      script.onerror = () => reject(new Error('gsi'));
      document.head.appendChild(script);
    });
  }

  private renderButton(host: HTMLElement): void {
    google.accounts.id.initialize({
      client_id: this.clientId,
      callback: (response: { credential: string }) => this.onCredential(response.credential),
    });
    google.accounts.id.renderButton(host, {
      type: 'standard', theme: 'outline', size: 'large', shape: 'pill', text: 'continue_with',
      logo_alignment: 'left', locale: 'fr', width: Math.min(Math.max(host.clientWidth, 200), 400),
    });
  }
}
