import { HttpErrorResponse } from '@angular/common/http';
import { NgOptimizedImage } from '@angular/common';
import { Component, ElementRef, computed, effect, inject, signal, viewChild } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { ApiError, PROFIL_OPTIONS, Profil, RegisterRequest, UserResponse } from '../../models/auth.models';
import { AuthService } from '../../services/auth.service';
import { Alert } from '../../shared/alert/alert';
import { Logo } from '../../shared/logo/logo';

interface ExtraField {
  name: string;
  label: string;
  placeholder: string;
  icon: string;
  wide?: boolean;
}

/** Champs complémentaires affichés selon le profil (facultatifs ; non transmis au serveur pour l'instant). */
const EXTRA_FIELDS: Record<Profil, readonly ExtraField[]> = {
  ELEVE_SECONDAIRE: [
    { name: 'etablissement', label: 'Établissement', placeholder: 'Lycée…', icon: 'school' },
    { name: 'niveau', label: 'Niveau scolaire', placeholder: '2e année, Bac…', icon: 'stairs' },
  ],
  ETUDIANT: [
    { name: 'etablissement', label: 'Université ou établissement', placeholder: 'Université…', icon: 'account_balance', wide: true },
    { name: 'specialite', label: 'Spécialité', placeholder: 'Informatique…', icon: 'menu_book' },
    { name: 'niveau', label: 'Niveau d\'études', placeholder: 'Licence 2, Master 1…', icon: 'stairs' },
  ],
  DEVELOPPEUR: [
    { name: 'specialite', label: 'Spécialité', placeholder: 'Front-end, Data…', icon: 'terminal' },
    { name: 'technologies', label: 'Technologies maîtrisées', placeholder: 'Angular, Java…', icon: 'code' },
  ],
  ENTREPRENEUR: [
    { name: 'entreprise', label: 'Nom de l\'entreprise', placeholder: 'Ma société', icon: 'business' },
    { name: 'secteur', label: 'Secteur d\'activité', placeholder: 'Numérique, conseil…', icon: 'category' },
  ],
};

declare const google: any; // Google Identity Services (script chargé à la demande)

type FieldName = 'nom' | 'prenom' | 'email' | 'motDePasse' | 'profil' | 'emailParent';

@Component({
  selector: 'app-register',
  imports: [ReactiveFormsModule, RouterLink, NgOptimizedImage, MatIconModule, MatProgressSpinnerModule, Alert, Logo],
  templateUrl: './register.html',
  styleUrl: './register.scss',
})
export class Register {
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  /** /register?role=parent : compte parent (pas de profil à choisir). */
  protected readonly modeParent = inject(ActivatedRoute).snapshot.queryParamMap.get('role') === 'parent';

  /** Élève du secondaire en premier, comme sur la maquette. */
  protected readonly profils = [...PROFIL_OPTIONS].sort(
    (a, b) => Number(b.value === 'ELEVE_SECONDAIRE') - Number(a.value === 'ELEVE_SECONDAIRE'),
  );
  protected readonly features = [
    { icon: 'groups', label: 'Collaboration facilitée' },
    { icon: 'event_available', label: 'Réservation en temps réel' },
    { icon: 'bolt', label: 'Un espace inspirant' },
  ] as const;
  protected readonly googleEnabled = signal(false);
  protected readonly googleChecked = signal(false);
  private readonly googleHost = viewChild<ElementRef<HTMLElement>>('googleBtn');
  private googleClientId = '';
  private googleRendered = false;
  protected readonly profilIcons: Record<Profil, string> = {
    ETUDIANT: 'account_balance',
    ELEVE_SECONDAIRE: 'school',
    DEVELOPPEUR: 'code',
    ENTREPRENEUR: 'business_center',
  };

  protected readonly form = this.fb.group({
    nom: ['', [Validators.required, Validators.maxLength(100)]],
    prenom: ['', [Validators.required, Validators.maxLength(100)]],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(150)]],
    motDePasse: ['', [Validators.required, Validators.minLength(8), Validators.maxLength(72)]],
    profil: this.fb.control<Profil | ''>('', this.modeParent ? [] : Validators.required),
    emailParent: ['', [Validators.email, Validators.maxLength(150)]],
  });

  /** Champs complémentaires (facultatifs), réinitialisés à chaque changement de profil. */
  protected readonly extrasForm = this.fb.group({
    etablissement: [''], niveau: [''], specialite: [''], technologies: [''], entreprise: [''], secteur: [''],
  });
  private readonly profilChoisi = signal<Profil | null>(null);
  protected readonly selectedExtras = computed(() => {
    const profil = this.profilChoisi();
    return profil ? EXTRA_FIELDS[profil] : null;
  });

  /** Le profil « élève du secondaire » exige l'e-mail d'un parent. */
  protected readonly eleveSecondaire = signal(false);

  protected readonly submitting = signal(false);
  /** Affichage du mot de passe en clair (bouton œil). */
  protected readonly hidePassword = signal(true);
  protected readonly errorMessage = signal<string | null>(null);

  constructor() {
    if (this.modeParent) return;
    this.authService.googleClientId().subscribe((id) => {
      this.googleClientId = id;
      this.googleEnabled.set(id !== '');
      this.googleChecked.set(true);
    });
    effect(() => {
      const host = this.googleHost();
      if (host && this.googleClientId && !this.googleRendered) {
        this.googleRendered = true;
        this.loadGoogleScript().then(() => this.renderGoogleButton(host.nativeElement));
      }
    });
  }

  private loadGoogleScript(): Promise<void> {
    return new Promise<void>((resolve, reject) => {
      if (typeof google !== 'undefined' && google.accounts) { resolve(); return; }
      const script = document.createElement('script');
      script.src = 'https://accounts.google.com/gsi/client';
      script.async = true;
      script.onload = () => resolve();
      script.onerror = () => reject(new Error('gsi'));
      document.head.appendChild(script);
    }).catch(() => this.errorMessage.set('Impossible de charger la connexion Google. Réessayez plus tard.'));
  }

  private renderGoogleButton(host: HTMLElement): void {
    if (typeof google === 'undefined' || !google.accounts) return;
    google.accounts.id.initialize({
      client_id: this.googleClientId,
      callback: (response: { credential: string }) => this.onGoogleCredential(response.credential),
    });
    google.accounts.id.renderButton(host, {
      type: 'standard', theme: 'outline', size: 'large', shape: 'pill', text: 'continue_with',
      logo_alignment: 'left', locale: 'fr', width: Math.min(Math.max(host.clientWidth, 200), 400),
    });
  }

  /** Jeton Google reçu : connexion, ou création du compte avec le profil choisi dans le formulaire. */
  private onGoogleCredential(credential: string): void {
    this.errorMessage.set(null);
    this.submitting.set(true);
    const raw = this.form.getRawValue();
    this.authService.loginWithGoogle({
      credential,
      profil: raw.profil || undefined,
      emailParent: this.eleveSecondaire() && raw.emailParent.trim() ? raw.emailParent.trim() : undefined,
    }).subscribe({
      next: () => {
        this.submitting.set(false);
        void this.router.navigateByUrl(this.homeUrl());
      },
      error: (error: HttpErrorResponse) => this.onError(error),
    });
  }

  private homeUrl(): string {
    switch (this.authService.currentUser()?.role) {
      case 'PARENT': return '/parent/dashboard';
      default: return '/accueil';
    }
  }

  protected onSubmit(): void {
    this.errorMessage.set(null);

    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    const raw = this.form.getRawValue();
    const request = (this.modeParent
      ? { nom: raw.nom, prenom: raw.prenom, email: raw.email, motDePasse: raw.motDePasse, role: 'PARENT' }
      : { ...raw, emailParent: this.eleveSecondaire() ? raw.emailParent.trim() : undefined }) as RegisterRequest;
    this.authService.register(request).subscribe({
      next: (user) => this.onSuccess(user),
      error: (error: HttpErrorResponse) => this.onError(error),
    });
  }

  /** Vrai si le champ est invalide et que l'utilisateur l'a touché (ou tenté de soumettre). */
  protected showError(name: FieldName): boolean {
    const control = this.form.controls[name];
    return control.invalid && (control.touched || control.dirty);
  }

  protected hasError(name: FieldName, error: string): boolean {
    return this.form.controls[name].hasError(error);
  }

  protected selectProfile(profil: Profil): void {
    const control = this.form.controls.profil;
    control.setValue(profil);
    control.markAsDirty();
    this.extrasForm.reset();
    this.profilChoisi.set(profil);
    const mineur = profil === 'ELEVE_SECONDAIRE';
    this.eleveSecondaire.set(mineur);
    const parent = this.form.controls.emailParent;
    parent.setValidators(mineur
      ? [Validators.required, Validators.email, Validators.maxLength(150)]
      : [Validators.email, Validators.maxLength(150)]);
    parent.updateValueAndValidity();
  }

  /** Message d'erreur renvoyé par le serveur pour ce champ (400 / 409), le cas échéant. */
  protected serverError(name: FieldName): string | null {
    const value = this.form.controls[name].errors?.['server'];
    return typeof value === 'string' ? value : null;
  }

  /** Compte créé : retour à la page de connexion, qui affiche le message de succès. */
  private onSuccess(user: UserResponse): void {
    this.submitting.set(false);
    this.form.reset({ profil: '' });
    this.eleveSecondaire.set(false);
    this.profilChoisi.set(null);
    void this.router.navigate(['/login'], { queryParams: { registered: '1', email: user.email } });
  }

  private onError(error: HttpErrorResponse): void {
    this.submitting.set(false);
    const body = error.error as Partial<ApiError> | null;

    if (error.status === 0) {
      this.errorMessage.set('Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.');
      return;
    }

    if (error.status === 400 || error.status === 409) {
      const fieldErrors = body?.fieldErrors ?? [];
      let mapped = false;
      for (const fe of fieldErrors) {
        const control = this.form.get(fe.field);
        if (control) {
          control.setErrors({ ...control.errors, server: fe.message });
          control.markAsTouched();
          mapped = true;
        }
      }
      if (!mapped) {
        this.errorMessage.set(body?.message ?? 'La demande est invalide.');
      }
      return;
    }

    if (error.status === 401) {
      this.errorMessage.set(body?.message ?? 'Connexion Google refusée.');
      return;
    }

    this.errorMessage.set('Une erreur est survenue. Veuillez réessayer plus tard.');
  }
}
