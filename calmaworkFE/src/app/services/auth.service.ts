import { HttpClient } from '@angular/common/http';
import { Injectable, PLATFORM_ID, computed, inject, signal } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Router } from '@angular/router';
import { Observable, catchError, finalize, map, of, tap } from 'rxjs';

import { environment } from '../../environments/environment';
import {
  LoginRequest,
  LoginResponse,
  RegisterRequest,
  UserResponse,
  UserSummary,
} from '../models/auth.models';

/** URL de base de l'API (à déplacer dans un fichier d'environnement au moment du déploiement). */
export const API_BASE_URL = environment.apiBaseUrl;

export const SESSION_STORAGE_KEY = 'calma.session';

interface Session {
  token: string;
  /** Instant d'expiration du token, en millisecondes (epoch). */
  expiresAt: number;
  user: UserSummary;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  private readonly session = signal<Session | null>(this.restoreSession());

  /** Utilisateur connecté, ou null. Réactif (utilisable dans les templates). */
  readonly currentUser = computed(() => this.session()?.user ?? null);
  readonly isAuthenticated = computed(() => this.session() !== null);

  register(request: RegisterRequest): Observable<UserResponse> {
    return this.http.post<UserResponse>(`${API_BASE_URL}/auth/register`, request);
  }

  login(request: LoginRequest): Observable<LoginResponse> {
    return this.http
      .post<LoginResponse>(`${API_BASE_URL}/auth/login`, request)
      .pipe(tap((response) => this.startSession(response)));
  }

  /** Client ID Google configuré côté serveur ('' si la connexion Google n'est pas activée). */
  googleClientId(): Observable<string> {
    return this.http
      .get<{ clientId: string }>(`${API_BASE_URL}/auth/google/config`)
      .pipe(map((r) => r.clientId ?? ''), catchError(() => of('')));
  }

  /** Connexion (ou création de compte, profil requis) avec le jeton d'identité Google. */
  loginWithGoogle(request: { credential: string; profil?: string; emailParent?: string }): Observable<LoginResponse> {
    return this.http
      .post<LoginResponse>(`${API_BASE_URL}/auth/google`, request)
      .pipe(tap((response) => this.startSession(response)));
  }

  /**
   * Révoque le token côté serveur puis termine la session locale.
   * La session locale est terminée même si le serveur est injoignable ou répond une erreur.
   */
  logout(): Observable<void> {
    const serverCall = this.hasValidSession()
      ? this.http.post<void>(`${API_BASE_URL}/auth/logout`, null)
      : of(undefined);
    return serverCall.pipe(
      catchError(() => of(undefined)),
      map(() => undefined),
      finalize(() => this.clearSession()),
    );
  }

  /** Vérifie la session auprès du serveur et rafraîchit les infos utilisateur (rôle, nom). */
  me(): Observable<UserSummary> {
    return this.http.get<UserSummary>(`${API_BASE_URL}/auth/me`).pipe(
      tap((user) => {
        const current = this.session();
        if (current) {
          this.persist({ ...current, user });
        }
      }),
    );
  }

  /**
   * Après modification du profil : si le serveur a émis un nouveau token (email changé), il remplace la session ;
   * sinon seules les informations affichées (nom, profil) sont rafraîchies.
   */
  applyProfilUpdate(user: UserResponse, session: LoginResponse | null): void {
    if (session) {
      this.startSession(session);
      return;
    }
    const current = this.session();
    if (current) {
      this.persist({ ...current, user: { ...current.user, nom: user.nom, prenom: user.prenom, profil: user.profil } });
    }
  }

  /** Token à envoyer au serveur, ou null s'il n'y a pas de session valide (expirée = supprimée). */
  getToken(): string | null {
    return this.hasValidSession() ? this.session()!.token : null;
  }

  hasValidSession(): boolean {
    const current = this.session();
    if (current && current.expiresAt <= Date.now()) {
      this.clearSession();
      return false;
    }
    return current !== null;
  }

  /** Appelé quand le serveur répond 401 (token expiré, révoqué ou invalide) : retour à la connexion. */
  expireSession(): void {
    const returnUrl = this.router.url;
    this.clearSession();
    if (!this.router.url.startsWith('/login')) {
      void this.router.navigate(['/login'], {
        queryParams: returnUrl && returnUrl !== '/' ? { returnUrl } : {},
      });
    }
  }

  private startSession(response: LoginResponse): void {
    this.persist({
      token: response.token,
      expiresAt: Date.now() + response.expiresIn * 1000,
      user: response.user,
    });
  }

  private persist(session: Session): void {
    this.session.set(session);
    if (this.isBrowser) {
      localStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(session));
    }
  }

  private clearSession(): void {
    this.session.set(null);
    if (this.isBrowser) {
      localStorage.removeItem(SESSION_STORAGE_KEY);
    }
  }

  private restoreSession(): Session | null {
    if (!this.isBrowser) {
      return null;
    }
    try {
      const raw = localStorage.getItem(SESSION_STORAGE_KEY);
      const stored = raw ? (JSON.parse(raw) as Session) : null;
      if (stored && stored.token && stored.expiresAt > Date.now()) {
        return stored;
      }
    } catch {
      // contenu corrompu : on repart d'une session vide
    }
    localStorage.removeItem(SESSION_STORAGE_KEY);
    return null;
  }
}
