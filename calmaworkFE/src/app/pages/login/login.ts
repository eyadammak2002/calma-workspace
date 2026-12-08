import { HttpErrorResponse } from '@angular/common/http';
import { NgOptimizedImage } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { ApiError } from '../../models/auth.models';
import { AuthService } from '../../services/auth.service';
import { Alert } from '../../shared/alert/alert';
import { GoogleAuth } from '../../shared/google-auth/google-auth';
import { Logo } from '../../shared/logo/logo';
import { CONTACT } from '../landing/landing.data';

type FieldName = 'email' | 'motDePasse';

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, RouterLink, NgOptimizedImage, MatIconModule, MatProgressSpinnerModule, Alert, Logo, GoogleAuth],
  templateUrl: './login.html',
  styleUrl: './login.scss',
})
export class Login {
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly form = this.fb.group({
    email: ['', [Validators.required, Validators.email]],
    motDePasse: ['', [Validators.required]],
  });

  protected readonly submitting = signal(false);
  /** Affichage du mot de passe en clair (bouton œil). */
  protected readonly hidePassword = signal(true);
  protected readonly errorMessage = signal<string | null>(null);
  /** Aide « Mot de passe oublié ? » : pas de réinitialisation en ligne, on oriente vers l'accueil. */
  protected readonly showForgotHelp = signal(false);
  protected readonly contact = CONTACT;

  /** Atouts affichés sous la présentation (partie gauche). */
  protected readonly features = [
    { icon: 'meeting_room', label: 'Des espaces adaptés à vos besoins' },
    { icon: 'event_available', label: 'Une réservation simple et rapide' },
    { icon: 'groups', label: 'Un environnement collaboratif' },
  ] as const;

  /** Affiché quand on arrive depuis la page d'inscription (?registered=1). */
  protected readonly successMessage = signal<string | null>(
    this.route.snapshot.queryParamMap.get('registered')
      ? 'Votre compte a été créé avec succès. Connectez-vous pour continuer.'
      : null,
  );

  constructor() {
    const email = this.route.snapshot.queryParamMap.get('email');
    if (email && this.successMessage()) {
      this.form.controls.email.setValue(email);
    }
  }

  protected onSubmit(): void {
    this.errorMessage.set(null);

    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.authService.login(this.form.getRawValue()).subscribe({
      next: () => {
        this.submitting.set(false);
        void this.router.navigateByUrl(this.targetUrl());
      },
      error: (error: HttpErrorResponse) => this.onError(error),
    });
  }

  protected showError(name: FieldName): boolean {
    const control = this.form.controls[name];
    return control.invalid && (control.touched || control.dirty);
  }

  protected hasError(name: FieldName, error: string): boolean {
    return this.form.controls[name].hasError(error);
  }

  /** Page demandée avant la redirection vers /login ; seules les URL internes sont acceptées. */
  private targetUrl(): string {
    const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl');
    if (returnUrl && returnUrl.startsWith('/') && !returnUrl.startsWith('//')) {
      return returnUrl;
    }
    const role = this.authService.currentUser()?.role;
    if (role === 'GERANT')         return '/gerant/dashboard';
    if (role === 'AGENT_SUIVI')    return '/suivi/dashboard';
    if (role === 'AGENT_PAIEMENT') return '/paiement/dashboard';
    if (role === 'PARENT')         return '/parent/dashboard';
    return '/accueil';
  }

  private onError(error: HttpErrorResponse): void {
    this.submitting.set(false);
    const body = error.error as Partial<ApiError> | null;

    if (error.status === 0) {
      this.errorMessage.set('Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.');
    } else if (error.status === 401) {
      // Message du serveur, identique pour email inconnu et mot de passe incorrect
      this.errorMessage.set(body?.message ?? 'Email ou mot de passe incorrect');
    } else if (error.status === 400) {
      this.errorMessage.set(body?.message ?? 'La demande est invalide.');
    } else {
      this.errorMessage.set('Une erreur est survenue. Veuillez réessayer plus tard.');
    }
  }
}
