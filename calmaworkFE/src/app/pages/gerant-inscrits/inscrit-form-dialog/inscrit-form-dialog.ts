import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';

import { ApiError, PROFIL_OPTIONS, Profil } from '../../../models/auth.models';
import { Inscrit } from '../../../models/inscrit.models';
import { InscritAdminService } from '../../../services/inscrit-admin.service';
import { Alert } from '../../../shared/alert/alert';

export interface InscritFormDialogData {
  inscrit: Inscrit;
}

type FieldName = 'nom' | 'prenom' | 'email' | 'profil' | 'emailParent';

/** Panneau latéral de modification d'un inscrit. Se ferme avec l'inscrit enregistré. */
@Component({
  selector: 'app-inscrit-form-dialog',
  imports: [ReactiveFormsModule, MatDialogModule, MatFormFieldModule, MatInputModule, MatIconModule, MatProgressSpinnerModule, Alert],
  templateUrl: './inscrit-form-dialog.html',
  styleUrl: './inscrit-form-dialog.scss',
})
export class InscritFormDialog {
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly service = inject(InscritAdminService);
  private readonly dialogRef = inject<MatDialogRef<InscritFormDialog, Inscrit>>(MatDialogRef);
  protected readonly data = inject<InscritFormDialogData>(MAT_DIALOG_DATA);

  protected readonly profils = PROFIL_OPTIONS;

  protected readonly form = this.fb.group({
    nom: [this.data.inscrit.nom, [Validators.required, Validators.maxLength(100)]],
    prenom: [this.data.inscrit.prenom, [Validators.required, Validators.maxLength(100)]],
    email: [this.data.inscrit.email, [Validators.required, Validators.email, Validators.maxLength(150)]],
    profil: this.fb.control<Profil | ''>(this.data.inscrit.profil ?? '', Validators.required),
    emailParent: [this.data.inscrit.emailParent ?? '', [Validators.email, Validators.maxLength(150)]],
  });

  protected readonly submitting = signal(false);
  protected readonly errorMessage = signal<string | null>(null);

  protected get estEleve(): boolean {
    return this.form.controls.profil.value === 'ELEVE_SECONDAIRE';
  }

  protected onSubmit(): void {
    this.errorMessage.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const v = this.form.getRawValue();
    this.submitting.set(true);
    this.service
      .update(this.data.inscrit.id, {
        nom: v.nom.trim(),
        prenom: v.prenom.trim(),
        email: v.email.trim(),
        profil: v.profil as Profil,
        emailParent: this.estEleve && v.emailParent.trim() ? v.emailParent.trim() : null,
      })
      .subscribe({
        next: (saved) => {
          this.submitting.set(false);
          this.dialogRef.close(saved);
        },
        error: (error: HttpErrorResponse) => this.onError(error),
      });
  }

  protected hasError(name: FieldName, error: string): boolean {
    return this.form.controls[name].hasError(error);
  }

  protected serverError(name: FieldName): string | null {
    const value = this.form.controls[name].errors?.['server'];
    return typeof value === 'string' ? value : null;
  }

  private onError(error: HttpErrorResponse): void {
    this.submitting.set(false);
    const body = error.error as Partial<ApiError> | null;
    if (error.status === 0) {
      this.errorMessage.set('Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.');
    } else if (error.status === 404) {
      this.errorMessage.set("Cet inscrit n'existe plus. Fermez le panneau et actualisez la liste.");
    } else if (error.status === 400 || error.status === 409) {
      let mapped = false;
      for (const fe of body?.fieldErrors ?? []) {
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
    } else if (error.status !== 401 && error.status !== 403) {
      this.errorMessage.set('Une erreur est survenue. Veuillez réessayer plus tard.');
    }
  }
}
