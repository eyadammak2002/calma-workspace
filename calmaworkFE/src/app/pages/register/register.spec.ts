import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { API_BASE_URL } from '../../services/auth.service';
import { Register } from './register';

describe('Register', () => {
  let fixture: ComponentFixture<Register>;
  let el: HTMLElement;
  let http: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;

  const input = (id: string) => el.querySelector<HTMLInputElement>(`#${id}`)!;
  const text = (testId: string) => el.querySelector(`[data-testid="${testId}"]`)?.textContent?.trim();

  function setValue(id: string, value: string): void {
    if (id === 'profil') {
      el.querySelector<HTMLButtonElement>(`[data-profile="${value}"]`)!.click();
      fixture.detectChanges();
      return;
    }
    const field = input(id);
    field.value = value;
    field.dispatchEvent(new Event('input'));
  }

  function fillValidForm(): void {
    setValue('nom', 'Ben Salah');
    setValue('prenom', 'Amine');
    setValue('email', 'amine@example.com');
    setValue('motDePasse', 'motdepasse123');
    setValue('profil', 'DEVELOPPEUR');
  }

  async function submit(): Promise<void> {
    el.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Register],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(Register);
    el = fixture.nativeElement;
    http = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture.detectChanges();
    // Config Google : non configurée dans les tests, le bouton reste masqué
    http.match((r) => r.url.endsWith('/auth/google/config')).forEach((r) => r.flush({ clientId: '' }));
  });

  afterEach(() => http.verify());

  it('propose quatre cartes de profil sélectionnables', () => {
    const cards = Array.from(el.querySelectorAll<HTMLButtonElement>('[data-testid="profil-option"]'));
    const labels = cards.map((card) => card.querySelector('.profile__label')?.textContent?.trim());
    expect(labels).toEqual([
      'Élève du secondaire',
      'Étudiant',
      'Développeur',
      'Entrepreneur',
    ]);
    expect(cards.every((card) => card.type === 'button')).toBe(true);
  });

  it('affiche les erreurs client et n\'appelle pas le serveur si le formulaire est invalide', async () => {
    setValue('email', 'pas-un-email');
    setValue('motDePasse', 'court');
    await submit();

    expect(text('nom-error')).toBe('Le nom est obligatoire.');
    expect(text('prenom-error')).toBe('Le prénom est obligatoire.');
    expect(text('email-error')).toBe('L\'email n\'est pas valide.');
    expect(text('motDePasse-error')).toBe('Le mot de passe doit contenir entre 8 et 72 caractères.');
    expect(text('profil-error')).toBe('Veuillez choisir un profil.');
    http.expectNone(`${API_BASE_URL}/auth/register`);
  });

  it('envoie l\'inscription puis redirige vers la page de connexion', async () => {
    fillValidForm();
    await submit();

    const req = http.expectOne(`${API_BASE_URL}/auth/register`);
    expect(req.request.body).toEqual({
      nom: 'Ben Salah',
      prenom: 'Amine',
      email: 'amine@example.com',
      motDePasse: 'motdepasse123',
      profil: 'DEVELOPPEUR',
    });
    req.flush({
      id: 1, nom: 'Ben Salah', prenom: 'Amine', email: 'amine@example.com',
      profil: 'DEVELOPPEUR', role: 'INSCRIT', dateCreation: '2026-01-15T10:00:00',
    });

    expect(navigate).toHaveBeenCalledWith(['/login'], {
      queryParams: { registered: '1', email: 'amine@example.com' },
    });
  });

  it('affiche l\'erreur 409 (email déjà utilisé) sous le champ email', async () => {
    fillValidForm();
    await submit();

    http.expectOne(`${API_BASE_URL}/auth/register`).flush(
      {
        status: 409, error: 'Conflict', message: 'Un compte existe déjà avec l\'email amine@example.com',
        path: '/api/auth/register', fieldErrors: [{ field: 'email', message: 'Cet email est déjà utilisé' }],
      },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();

    expect(text('email-error')).toBe('Cet email est déjà utilisé');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('affiche les erreurs par champ renvoyées par le serveur (400)', async () => {
    fillValidForm();
    await submit();

    http.expectOne(`${API_BASE_URL}/auth/register`).flush(
      {
        status: 400, error: 'Bad Request', message: 'Des champs sont invalides', path: '/api/auth/register',
        fieldErrors: [{ field: 'motDePasse', message: 'Le mot de passe est trop faible' }],
      },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();

    expect(text('motDePasse-error')).toBe('Le mot de passe est trop faible');
  });

  it('affiche un message général si le serveur est injoignable', async () => {
    fillValidForm();
    await submit();

    http.expectOne(`${API_BASE_URL}/auth/register`).error(new ProgressEvent('error'));
    fixture.detectChanges();

    expect(text('error-message')).toContain('Impossible de joindre le serveur');
  });
});
