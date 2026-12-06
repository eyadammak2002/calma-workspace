import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import {
  AgentAbonnementStats,
  SubscriptionManagerStats,
  SubscriptionPayment,
  SubscriptionPlan,
  SubscriptionPlanRequest,
  UserSubscription,
} from '../models/subscription.models';
import { API_BASE_URL } from './auth.service';

@Injectable({ providedIn: 'root' })
export class SubscriptionService {
  private readonly http = inject(HttpClient);
  private readonly memberUrl = `${API_BASE_URL}/abonnements`;
  private readonly managerUrl = `${API_BASE_URL}/gerant/abonnements`;
  private readonly agentUrl = `${API_BASE_URL}/paiements/abonnements`;

  agentHistorique(): Observable<SubscriptionPayment[]> {
    return this.http.get<SubscriptionPayment[]>(`${this.agentUrl}/historique`);
  }

  agentStats(): Observable<AgentAbonnementStats> {
    return this.http.get<AgentAbonnementStats>(`${this.agentUrl}/stats`);
  }

  offres(): Observable<SubscriptionPlan[]> {
    return this.http.get<SubscriptionPlan[]>(`${this.memberUrl}/offres`);
  }

  mesAbonnements(): Observable<UserSubscription[]> {
    return this.http.get<UserSubscription[]>(`${this.memberUrl}/me`);
  }

  souscrire(planId: number): Observable<UserSubscription> {
    return this.http.post<UserSubscription>(`${this.memberUrl}/me`, { planId });
  }

  annuler(subscriptionId: number): Observable<UserSubscription> {
    return this.http.post<UserSubscription>(`${this.memberUrl}/me/${subscriptionId}/annuler`, {});
  }

  renouveler(subscriptionId: number): Observable<UserSubscription> {
    return this.http.post<UserSubscription>(`${this.memberUrl}/me/${subscriptionId}/renouveler`, {});
  }

  plansManager(): Observable<SubscriptionPlan[]> {
    return this.http.get<SubscriptionPlan[]>(`${this.managerUrl}/plans`);
  }

  creerPlan(request: SubscriptionPlanRequest): Observable<SubscriptionPlan> {
    return this.http.post<SubscriptionPlan>(`${this.managerUrl}/plans`, request);
  }

  modifierPlan(id: number, request: SubscriptionPlanRequest): Observable<SubscriptionPlan> {
    return this.http.put<SubscriptionPlan>(`${this.managerUrl}/plans/${id}`, request);
  }

  archiverPlan(id: number): Observable<void> {
    return this.http.delete<void>(`${this.managerUrl}/plans/${id}`);
  }

  abonnes(): Observable<UserSubscription[]> {
    return this.http.get<UserSubscription[]>(`${this.managerUrl}/abonnes`);
  }

  statistiquesFiltrees(filters: { dateDebut: string; dateFin: string; planId: number | null; status: string }): Observable<SubscriptionManagerStats> {
    let params = new HttpParams();
    if (filters.dateDebut) params = params.set('dateDebut', filters.dateDebut);
    if (filters.dateFin) params = params.set('dateFin', filters.dateFin);
    if (filters.planId !== null) params = params.set('planId', filters.planId);
    if (filters.status) params = params.set('status', filters.status);
    return this.http.get<SubscriptionManagerStats>(`${this.managerUrl}/statistiques`, { params });
  }

  paiementsAConfirmer(): Observable<SubscriptionPayment[]> {
    return this.http.get<SubscriptionPayment[]>(`${this.agentUrl}/a-confirmer`);
  }

  confirmerPaiement(id: number, method: 'ESPECES' | 'CARTE'): Observable<SubscriptionPayment> {
    return this.http.post<SubscriptionPayment>(`${this.agentUrl}/${id}/confirmer`, { method });
  }

  marquerEchec(id: number): Observable<SubscriptionPayment> {
    return this.http.post<SubscriptionPayment>(`${this.agentUrl}/${id}/echec`, {});
  }

  recuPdf(paymentId: number): Observable<Blob> {
    return this.http.get(`${this.memberUrl}/me/paiements/${paymentId}/recu/pdf`, { responseType: 'blob' });
  }
}
