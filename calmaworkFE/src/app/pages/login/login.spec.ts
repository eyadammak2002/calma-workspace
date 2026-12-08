import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { API_BASE_URL } from '../../services/auth.service';
import { Login } from './login';

describe('Login', () => {
  let fixture: ComponentFixture<Login>;
  let el: HTMLElement;
  let http: HttpTestingController;
  let navigateByUrl: ReturnType<typeof vi.spyOn>;

  const text = (testId: string) => el.querySelector(`[data-testid="${testId}"]`)?.textContent?.trim();

  function setValue(id: string, value: string): void {
    const input = el.querySelector<HTMLInputElement>(`#${id}`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  async function submit(): Promise<void> {
    el.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
  }

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [Login],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(Login);
    el = fixture.nativeElement;
    http = TestBed.inject(HttpTestingController);
    navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    fixture.detectChanges();
    // Config Google : non configurée dans les tests, le bouton reste masqué
    http.match((r) => r.url.endsWith('/auth/google/config')).forEach((r) => r.flush({ clientId: '' }));
  });

  afterEach(() => http.verify());

  it('valide les champs côté client et n\'appelle pas le serveur si le formulaire est invalide', async () => {
    setValue('email', 'pas-un-email');
    await submit();

    expect(text('email-error')).toBe('L\'email n\'est pas valide.');
    expect(text('motDePasse-error')).toBe('Le mot de passe est obligatoire.');
    http.expectNone(`${API_BASE_URL}/auth/login`);
  });

  it('connexion réussie : envoie les identifiants puis redirige vers l\'accueil', async () => {
    setValue('email', 'amine@example.com');
    setValue('motDePasse', 'motdepasse123');
    await submit();

    const req = http.expectOne(`${API_BASE_URL}/auth/login`);
    expect(req.request.body).toEqual({ email: 'amine@example.com', motDePasse: 'motdepasse123' });
    req.flush({
      token: 'jwt-123',
      tokenType: 'Bearer',
      expiresIn: 3600,
      user: { id: 7, nom: 'Ben Salah', profil: 'DEVELOPPEUR', role: 'INSCRIT' },
    });

    expect(navigateByUrl).toHaveBeenCalledWith('/accueil');
  });

  it('mot de passe incorrect : affiche le message d\'erreur du serveur et ne redirige pas', async () => {
    setValue('email', 'amine@example.com');
    setValue('motDePasse', 'faux-mot-de-passe');
    await submit();

    http.expectOne(`${API_BASE_URL}/auth/login`).flush(
      { status: 401, error: 'Unauthorized', message: 'Email ou mot de passe incorrect', path: '/api/auth/login' },
      { status: 401, statusText: 'Unauthorized' },
    );
    fixture.detectChanges();

    expect(text('error-message')).toBe('Email ou mot de passe incorrect');
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('serveur injoignable : affiche un message général', async () => {
    setValue('email', 'amine@example.com');
    setValue('motDePasse', 'motdepasse123');
    await submit();

    http.expectOne(`${API_BASE_URL}/auth/login`).error(new ProgressEvent('error'));
    fixture.detectChanges();

    expect(text('error-message')).toContain('Impossible de joindre le serveur');
  });

  it('arrivée depuis l\'inscription : affiche le message de succès et pré-remplit l\'email', async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [Login],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: new Map([['registered', '1'], ['email', 'amine@example.com']]) } },
        },
      ],
    }).compileComponents();
    const registered = TestBed.createComponent(Login);
    registered.detectChanges();
    const root = registered.nativeElement as HTMLElement;

    expect(root.querySelector('[data-testid="success-message"]')?.textContent).toContain('créé avec succès');
    expect(root.querySelector<HTMLInputElement>('#email')!.value).toBe('amine@example.com');
  });
});
