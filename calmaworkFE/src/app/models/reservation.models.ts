import { TypeSalle } from './salle.models';

/** US09 : individuelle (1 participant) ou en groupe (2 participants minimum, capacité de la salle maximum). */
export type TypeReservation = 'INDIVIDUELLE' | 'GROUPE';
export type StatutReservation = 'EN_ATTENTE_AUTORISATION' | 'CONFIRMEE' | 'ANNULEE' | 'TERMINEE';
export type StatutPaiement = 'EN_ATTENTE' | 'PAYE';

export interface TypeReservationOption {
  value: TypeReservation;
  label: string;
  hint: string;
  icon: string;
}

export const TYPE_RESERVATION_OPTIONS: readonly TypeReservationOption[] = [
  { value: 'INDIVIDUELLE', label: 'Individuelle', hint: 'Révision ou tâche personnelle', icon: 'person' },
  { value: 'GROUPE', label: 'En groupe', hint: 'Réunion ou formation', icon: 'groups' },
];

/** Corps de POST /api/reservations. Date « YYYY-MM-DD », heures « HH:mm ». */
export interface CreateReservationRequest {
  salleId: number;
  date: string;
  heureDebut: string;
  heureFin: string;
  typeReservation: TypeReservation;
  /** Ignoré (forcé à 1) par le serveur pour une réservation individuelle. */
  nombreParticipants: number | null;
  /** US2 : obligatoire pour les élèves du secondaire ; ignoré par le serveur pour les autres profils. */
  emailParent?: string;
}

export interface Reservation {
  id: number;
  userId: number;
  salleId: number;
  salleNom: string;
  salleType: TypeSalle;
  salleTypeLibelle: string;
  date: string;
  heureDebut: string;
  heureFin: string;
  typeReservation: TypeReservation;
  nombreParticipants: number;
  statut: StatutReservation;
  statutPaiement: StatutPaiement;
  montantTotal: number | null;
  montantAvantReduction?: number | null;
  montantReduction?: number;
  heuresInclusesAppliquees?: number;
  abonnementId?: number | null;
  createdAt: string;
  qrCodeToken?: string | null;
}

/** Réponse 201 : message de confirmation prêt à afficher + détail. */
export interface ReservationCreated {
  message: string;
  reservation: Reservation;
}

/** Réponse de GET /api/reservations/me (US12). */
export interface MesReservations {
  /** Fin dans le futur et non annulées, de la plus proche à la plus lointaine. */
  aVenir: Reservation[];
  /** Fin atteinte ou annulées, de la plus récente à la plus ancienne. */
  passees: Reservation[];
}

export const STATUT_RESERVATION_LABELS: Record<StatutReservation, { label: string; icon: string }> = {
  EN_ATTENTE_AUTORISATION: { label: 'En attente d\'autorisation', icon: 'pending' },
  CONFIRMEE: { label: 'Confirmée', icon: 'check_circle' },
  TERMINEE: { label: 'Terminée', icon: 'task_alt' },
  ANNULEE: { label: 'Annulée', icon: 'cancel' },
};

export const STATUT_PAIEMENT_LABELS: Record<StatutPaiement, { label: string; icon: string }> = {
  EN_ATTENTE: { label: 'Paiement en attente', icon: 'hourglass_top' },
  PAYE: { label: 'Payé', icon: 'paid' },
};

/** US13 : réponse de GET /api/salles/{id}/creneaux-valides. Heures « HH:mm ». */
export interface CreneauxValides {
  salleId: number;
  salleNom: string;
  salleTypeLibelle: string;
  capacite: number;
  date: string;
  participants: number;
  regles: {
    heureOuverture: string;
    heureFermeture: string;
    dureeMaxMinutes: number;
    tempsBattementMinutes: number;
    /** Granularité de la grille des créneaux. */
    pasMinutes: number;
  };
  /** Périodes entièrement libres (temps de battement déjà retiré). */
  plagesLibres: { heureDebut: string; heureFin: string }[];
  /** Débuts réservables, chacun avec ses heures de fin autorisées. */
  creneaux: { heureDebut: string; heuresFin: string[] }[];
}

/** US13 : réponse 200 de POST /api/reservations/validate-slot (sinon 400 / 409 comme la création). */
export interface ValidationCreneau {
  valide: boolean;
  message: string;
  nombreParticipants: number;
}

/**
 * Corps de PATCH /api/reservations/{id} (US1 : modification).
 * Inclut salleId pour que le backend puisse appliquer les règles de la salle.
 */
export interface ModifierReservationRequest {
  salleId: number;
  date: string;
  heureDebut: string;
  heureFin: string;
  typeReservation: TypeReservation;
  nombreParticipants: number | null;
}

/** Réponse de PATCH /api/reservations/{id}/annuler (US1 : annulation). */
export type AnnulerReservationResponse = Reservation;

/** Une réservation peut être modifiée si elle est CONFIRMEE et dans le futur. */
export function peutModifier(r: Reservation): boolean {
  if (r.statut !== 'CONFIRMEE') return false;
  const [y, m, d] = r.date.split('-').map(Number);
  const [hh, mm] = r.heureDebut.split(':').map(Number);
  return new Date(y, m - 1, d, hh, mm) > new Date();
}

/** Une réservation peut être annulée si elle est CONFIRMEE ou EN_ATTENTE_AUTORISATION et dans le futur. */
export function peutAnnuler(r: Reservation): boolean {
  if (r.statut !== 'CONFIRMEE' && r.statut !== 'EN_ATTENTE_AUTORISATION') return false;
  const [y, m, d] = r.date.split('-').map(Number);
  const [hh, mm] = r.heureDebut.split(':').map(Number);
  return new Date(y, m - 1, d, hh, mm) > new Date();
}

/** US15 : réponse de POST /api/reservations/preview — récapitulatif et tarif calculé, sans réservation. */
export interface ReservationPreview {
  salleId: number;
  salleNom: string;
  salleTypeLibelle: string;
  date: string;
  heureDebut: string;
  heureFin: string;
  dureeMinutes: number;
  typeReservation: TypeReservation;
  nombreParticipants: number;
  tarifHoraire: number;
  tarifJournalier: number;
  montantHoraire: number;
  montantTotal: number;
  montantAvantReduction?: number;
  montantReduction?: number;
  heuresInclusesAppliquees?: number;
  abonnementId?: number | null;
  /** Formule d'abonnement appliquée et son taux de remise (%). */
  abonnementNom?: string | null;
  tauxReduction?: number | null;
  /** Abonnement non appliqué : raison à afficher (type de salle, période, quota…). */
  abonnementMotifRefus?: string | null;
  modeRetenu: 'HORAIRE' | 'JOURNALIER';
  devise: string;
}
