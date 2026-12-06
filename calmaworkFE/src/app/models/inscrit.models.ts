import { Profil } from './auth.models';

/** Un inscrit tel que le gérant le consulte (GET /gerant/inscrits). */
export interface Inscrit {
  id: number;
  nom: string;
  prenom: string;
  email: string;
  profil: Profil | null;
  emailParent: string | null;
  actif: boolean;
  dateCreation: string;
}

export interface UpdateInscritRequest {
  nom: string;
  prenom: string;
  email: string;
  profil: Profil;
  emailParent: string | null;
}
