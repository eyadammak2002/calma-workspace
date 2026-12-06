import { TypeSalle } from './salle.models';

export type StatutAbonnement =
  | 'EN_ATTENTE_PAIEMENT'
  | 'ACTIF'
  | 'EN_ATTENTE_RENOUVELLEMENT'
  | 'PAIEMENT_ECHOUE'
  | 'SUSPENDU'
  | 'ANNULE'
  | 'EXPIRE';

export type StatutPaiementAbonnement = 'EN_ATTENTE' | 'PAYE' | 'ECHEC' | 'ANNULE';
export type ModePaiementAbonnement = 'ESPECES' | 'CARTE';

export interface SubscriptionPlan {
  id: number;
  name: string;
  description: string;
  monthlyPrice: number;
  currency: string;
  includedHours: number | null;
  discountPercentage: number;
  allowedRoomTypes: TypeSalle[];
  maxReservations: number | null;
  terms: string;
  active: boolean;
  subscriberCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface SubscriptionPlanRequest {
  name: string;
  description: string;
  monthlyPrice: number;
  currency: string;
  includedHours: number | null;
  discountPercentage: number;
  allowedRoomTypes: TypeSalle[];
  maxReservations: number | null;
  terms: string;
  active: boolean;
}

export interface SubscriptionPayment {
  id: number;
  subscriptionId: number;
  planName: string;
  amount: number;
  currency: string;
  reference: string;
  status: StatutPaiementAbonnement;
  method: ModePaiementAbonnement | null;
  paymentDate: string | null;
  createdAt: string;
  inscritNom: string;
  inscritEmail: string;
}

export interface UserSubscription {
  id: number;
  planId: number;
  planName: string;
  monthlyPrice: number;
  currency: string;
  includedHours: number | null;
  discountPercentage: number;
  allowedRoomTypes: string;
  maxReservations: number | null;
  terms: string;
  status: StatutAbonnement;
  startDate: string | null;
  currentPeriodStart: string | null;
  currentPeriodEnd: string | null;
  cancelAtPeriodEnd: boolean;
  usedIncludedHours: number;
  payments: SubscriptionPayment[];
}

export interface AgentAbonnementStats {
  paiementsEnAttente: number;
  paiementsConfirmesMois: number;
  abonnementsActifs: number;
  montantEncaisseMois: number;
}

export interface SubscriptionManagerStats {
  totalSubscribers: number;
  activeSubscriptions: number;
  expiredSubscriptions: number;
  cancelledSubscriptions: number;
  failedPayments: number;
  monthlyRevenue: number;
  popularPlans: { planId: number; name: string; subscribers: number }[];
}
