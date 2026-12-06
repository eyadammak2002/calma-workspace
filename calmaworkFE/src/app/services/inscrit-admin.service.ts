import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { Inscrit, UpdateInscritRequest } from '../models/inscrit.models';
import { API_BASE_URL } from './auth.service';

/** Gestion des inscrits par le gérant (API /api/gerant/inscrits). */
@Injectable({ providedIn: 'root' })
export class InscritAdminService {
  private readonly http = inject(HttpClient);
  private readonly url = `${API_BASE_URL}/gerant/inscrits`;

  list(): Observable<Inscrit[]> {
    return this.http.get<Inscrit[]>(this.url);
  }

  update(id: number, request: UpdateInscritRequest): Observable<Inscrit> {
    return this.http.put<Inscrit>(`${this.url}/${id}`, request);
  }

  setActif(id: number, actif: boolean): Observable<Inscrit> {
    return this.http.patch<Inscrit>(`${this.url}/${id}`, { actif });
  }

  /** 204 ; 409 si l'inscrit a un historique (le désactiver à la place). */
  delete(id: number): Observable<void> {
    return this.http.delete<void>(`${this.url}/${id}`);
  }
}
