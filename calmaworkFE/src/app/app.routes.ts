import { inject } from '@angular/core';
import { Routes, Router } from '@angular/router';

import { authGuard } from './guards/auth.guard';
import { roleGuard } from './guards/role.guard';
import { AuthService } from './services/auth.service';

// Pages chargées à la demande (lazy) : le bundle initial reste léger malgré Angular Material.
export const routes: Routes = [
  // Page d'accueil publique (vitrine) : elle a son propre en-tête et pied de page (data.publicLayout)
  {
    path: '',
    pathMatch: 'full',
    loadComponent: () => import('./pages/landing/landing').then((m) => m.Landing),
    data: { publicLayout: true },
    title: 'Calma WorkSpace - Coworking et salles de réunion à Tunis',
  },
  {
    path: 'login',
    loadComponent: () => import('./pages/login/login').then((m) => m.Login),
    // Page plein écran (présentation + formulaire) : pas de barre de navigation ni de pied de page génériques
    data: { publicLayout: true },
    title: 'Connexion - Calma WorkSpace',
  },
  // US2 : page publique de décision parentale — accessible sans compte ni connexion
  {
    path: 'autorisation/:token',
    loadComponent: () =>
      import('./pages/autorisation-parentale/autorisation-parentale').then(
        (m) => m.AutorisationParentalePage,
      ),
    data: { publicLayout: true },
    title: 'Autorisation parentale - Calma WorkSpace',
  },
  {
    path: 'parent/inscription/:token',
    loadComponent: () => import('./pages/parent-inscription/parent-inscription').then((m) => m.ParentInscription),
    title: 'Créer mon compte parent - Calma WorkSpace',
  },
  // Profil parental : réservations des enfants et décisions d'autorisation (compte PARENT)
  {
    path: 'parent',
    canActivate: [roleGuard],
    data: { roles: ['PARENT'], parentLayout: true },
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
      {
        path: 'dashboard',
        loadComponent: () => import('./pages/parent-espace/parent-espace').then((m) => m.ParentEspace),
        data: { vue: 'dashboard' },
        title: 'Espace parent - Calma WorkSpace',
      },
      {
        path: 'autorisations',
        loadComponent: () => import('./pages/parent-espace/parent-espace').then((m) => m.ParentEspace),
        data: { vue: 'autorisations' },
        title: 'Autorisations - Calma WorkSpace',
      },
      {
        path: 'profil',
        loadComponent: () => import('./pages/profil/profil').then((m) => m.ProfilPage),
        title: 'Mon profil - Calma WorkSpace',
      },
    ],
  },
  {
    path: 'register',
    loadComponent: () => import('./pages/register/register').then((m) => m.Register),
    data: { publicLayout: true },
    title: 'Créer un compte - Calma WorkSpace',
  },
  // Routes protégées : ajouter canActivate: [authGuard] (US03 : data + guard de rôle si besoin)
  {
    path: 'accueil',
    loadComponent: () => import('./pages/home/home').then((m) => m.Home),
    canActivate: [
      authGuard,
      () => {
        const role = inject(AuthService).currentUser()?.role;
        const router = inject(Router);
        if (role === 'GERANT')         return router.createUrlTree(['/gerant/dashboard']);
        if (role === 'AGENT_SUIVI')    return router.createUrlTree(['/suivi/dashboard']);
        if (role === 'AGENT_PAIEMENT') return router.createUrlTree(['/paiement/dashboard']);
        return true;
      },
    ],
    data: { profileLayout: true },
    title: 'Accueil - Calma WorkSpace',
  },
  // Extension 10 : profil de l'utilisateur connecté, tous rôles confondus
  {
    path: 'profil',
    loadComponent: () => import('./pages/profil/profil').then((m) => m.ProfilPage),
    canActivate: [authGuard],
    data: { profileLayout: true },
    title: 'Mon profil - Calma WorkSpace',
  },
  {
    path: 'parametres-notifications',
    loadComponent: () =>
      import('./pages/notification-preferences/notification-preferences').then((m) => m.NotificationPreferencesPage),
    canActivate: [authGuard],
    data: { profileLayout: true },
    title: 'Paramètres de notification - Calma WorkSpace',
  },
  // US09 : réservation d'une salle, réservée aux inscrits (le serveur renvoie aussi 403 aux autres rôles)
  {
    path: 'reserver',
    loadComponent: () => import('./pages/reserver/reserver').then((m) => m.Reserver),
    canActivate: [roleGuard],
    data: { roles: ['INSCRIT'], profileLayout: true },
    title: 'Réserver une salle - Calma WorkSpace',
  },
  // US12 : suivi de ses réservations (à venir / passées), réservé aux inscrits
  {
    path: 'mes-reservations',
    loadComponent: () => import('./pages/mes-reservations/mes-reservations').then((m) => m.MesReservationsPage),
    canActivate: [roleGuard],
    data: { roles: ['INSCRIT'], profileLayout: true },
    title: 'Mes réservations - Calma WorkSpace',
  },
  {
    path: 'mon-abonnement',
    loadComponent: () => import('./pages/mon-abonnement/mon-abonnement').then((m) => m.MonAbonnement),
    canActivate: [roleGuard],
    data: { roles: ['INSCRIT'], profileLayout: true },
    title: 'Mon abonnement - Calma WorkSpace',
  },
  // US2 : historique consultatif des demandes d'autorisation parentale de l'élève
  {
    path: 'mes-autorisations',
    loadComponent: () =>
      import('./pages/autorisations-historique/autorisations-historique').then((m) => m.AutorisationsHistorique),
    canActivate: [roleGuard],
    data: { roles: ['INSCRIT'], profileLayout: true },
    title: 'Autorisations parentales - Calma WorkSpace',
  },
  // Espace gérant : menu latéral (data.adminLayout), réservé au rôle GERANT (roleGuard + data.roles)
  {
    path: 'gerant',
    canActivate: [roleGuard],
    data: { roles: ['GERANT'], adminLayout: true },
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
      {
        path: 'dashboard',
        loadComponent: () => import('./pages/gerant-dashboard/gerant-dashboard').then((m) => m.GerantDashboard),
        title: 'Dashboard - Calma WorkSpace',
      },
      {
        path: 'agents',
        loadComponent: () => import('./pages/gerant-agents/gerant-agents').then((m) => m.GerantAgents),
        title: 'Gestion des agents - Calma WorkSpace',
      },
      {
        path: 'inscrits',
        loadComponent: () => import('./pages/gerant-inscrits/gerant-inscrits').then((m) => m.GerantInscrits),
        title: 'Gestion des inscrits - Calma WorkSpace',
      },
      {
        path: 'salles',
        loadComponent: () => import('./pages/gerant-salles/gerant-salles').then((m) => m.GerantSalles),
        title: 'Gestion des salles - Calma WorkSpace',
      },
      {
        path: 'regles',
        loadComponent: () => import('./pages/gerant-regles/gerant-regles').then((m) => m.GerantRegles),
        title: 'Règles de réservation - Calma WorkSpace',
      },
      {
        path: 'tarifs',
        loadComponent: () => import('./pages/gerant-tarifs/gerant-tarifs').then((m) => m.GerantTarifs),
        title: 'Tarification - Calma WorkSpace',
      },
      // Même page « Planning du jour » que l'agent de suivi, dans la mise en page de l'espace gérant
      {
        path: 'planning',
        loadComponent: () => import('./pages/suivi-planning/suivi-planning').then((m) => m.SuiviPlanning),
        title: 'Planning du jour - Calma WorkSpace',
      },
      {
        path: 'abonnements',
        loadComponent: () => import('./pages/gerant-abonnements/gerant-abonnements').then((m) => m.GerantAbonnements),
        title: 'Gestion des abonnements - Calma WorkSpace',
      },
      {
        path: 'notifications',
        loadComponent: () =>
          import('./pages/gerant-notifications/gerant-notifications').then((m) => m.GerantNotifications),
        title: 'Gestion des notifications - Calma WorkSpace',
      },
      // US2 : consultation seule — le gérant n'intervient jamais dans la décision parentale
      {
        path: 'autorisations',
        loadComponent: () =>
          import('./pages/autorisations-historique/autorisations-historique').then((m) => m.AutorisationsHistorique),
        data: { espace: 'gerant' },
        title: 'Autorisations parentales - Calma WorkSpace',
      },
      // Même page « Mon profil », dans la mise en page de l'espace gérant
      {
        path: 'profil',
        loadComponent: () => import('./pages/profil/profil').then((m) => m.ProfilPage),
        title: 'Mon profil - Calma WorkSpace',
      },
      // Réservations : tableau de bord de toutes les réservations
      {
        path: 'reservations',
        loadComponent: () =>
          import('./pages/gerant-reservations/gerant-reservations').then((m) => m.GerantReservations),
        title: 'Réservations - Calma WorkSpace',
      },
      // Fonctionnalités pas encore développées : page « Bientôt disponible »
      ...(['rapports', 'parametres'] as const).map((path) => ({
        path,
        loadComponent: () => import('./pages/gerant-a-venir/gerant-a-venir').then((m) => m.GerantAVenir),
        data: { feature: path },
        title: 'Bientôt disponible - Calma WorkSpace',
      })),
    ],
  },
  // US18 : planning du jour par salle, réservé à l'agent de suivi (et au gérant)
  {
    path: 'planning',
    loadComponent: () => import('./pages/agent-suivi/agent-suivi').then((m) => m.AgentSuivi),
    canActivate: [roleGuard],
    data: { roles: ['AGENT_SUIVI', 'GERANT'] },
    title: 'Planning du jour - Calma WorkSpace',
  },
  // Espace agent de suivi : sidebar + dashboard (US18, US19)
  {
    path: 'suivi',
    canActivate: [roleGuard],
    data: { roles: ['AGENT_SUIVI'], suiviLayout: true },
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
      {
        path: 'dashboard',
        loadComponent: () => import('./pages/suivi-dashboard/suivi-dashboard').then((m) => m.SuiviDashboard),
        title: 'Tableau de bord - Calma WorkSpace',
      },
      {
        path: 'planning',
        loadComponent: () => import('./pages/suivi-planning/suivi-planning').then((m) => m.SuiviPlanning),
        title: 'Planning du jour - Calma WorkSpace',
      },
      {
        path: 'occupation',
        loadComponent: () => import('./pages/suivi-occupation/suivi-occupation').then((m) => m.SuiviOccupation),
        title: 'Suivi des salles - Calma WorkSpace',
      },
      {
        path: 'check-in',
        loadComponent: () => import('./pages/suivi-check-in/suivi-check-in').then((m) => m.SuiviCheckIn),
        title: 'Check-in et présences - Calma WorkSpace',
      },
      {
        path: 'profil',
        loadComponent: () => import('./pages/profil/profil').then((m) => m.ProfilPage),
        title: 'Mon profil - Calma WorkSpace',
      },
      {
        path: 'alertes',
        loadComponent: () => import('./pages/suivi-alertes/suivi-alertes').then((m) => m.SuiviAlertes),
        title: 'Alertes - Calma WorkSpace',
      },
      {
        path: 'rapports',
        loadComponent: () => import('./pages/suivi-rapports/suivi-rapports').then((m) => m.SuiviRapports),
        title: 'Rapports - Calma WorkSpace',
      },
    ],
  },
  // US16 : encaissement des réservations, réservé au rôle AGENT_PAIEMENT
  {
    path: 'encaissement',
    loadComponent: () => import('./pages/agent-paiement/agent-paiement').then((m) => m.AgentPaiement),
    canActivate: [roleGuard],
    data: { roles: ['AGENT_PAIEMENT'] },
    title: 'Encaissement - Calma WorkSpace',
  },
  // Espace agent de paiement : sidebar + dashboard
  {
    path: 'paiement',
    canActivate: [roleGuard],
    data: { roles: ['AGENT_PAIEMENT'], paiementLayout: true },
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
      {
        path: 'dashboard',
        loadComponent: () => import('./pages/paiement-dashboard/paiement-dashboard').then((m) => m.PaiementDashboard),
        title: 'Tableau de bord paiements - Calma WorkSpace',
      },
      {
        path: 'paiements',
        loadComponent: () => import('./pages/paiement-liste/paiement-liste').then((m) => m.PaiementListe),
        title: 'Historique des paiements - Calma WorkSpace',
      },
      {
        path: 'reservations',
        loadComponent: () => import('./pages/paiement-reservations/paiement-reservations').then((m) => m.PaiementReservations),
        title: 'Réservations à encaisser - Calma WorkSpace',
      },
      {
        path: 'abonnements',
        loadComponent: () =>
          import('./pages/paiement-abonnements/paiement-abonnements').then((m) => m.PaiementAbonnements),
        title: 'Paiements des abonnements - Calma WorkSpace',
      },
      {
        path: 'impayees',
        loadComponent: () =>
          import('./pages/paiement-impayees/paiement-impayees').then((m) => m.PaiementImpayees),
        title: 'Réservations impayées - Calma WorkSpace',
      },
      {
        path: 'rapports',
        loadComponent: () => import('./pages/paiement-rapports/paiement-rapports').then((m) => m.PaiementRapports),
        title: 'Rapports financiers - Calma WorkSpace',
      },
      ...(['parametres', 'assistance'] as const).map((path) => ({
        path,
        loadComponent: () => import('./pages/gerant-a-venir/gerant-a-venir').then((m) => m.GerantAVenir),
        data: { feature: path },
        title: 'Bientôt disponible - Calma WorkSpace',
      })),
    ],
  },
  {
    path: 'acces-refuse',
    loadComponent: () => import('./pages/access-denied/access-denied').then((m) => m.AccessDenied),
    title: 'Accès refusé - Calma WorkSpace',
  },
  // Guide de style (non lié dans la navigation) : référence visuelle des composants
  {
    path: 'design-system',
    loadComponent: () => import('./pages/design-system/design-system').then((m) => m.DesignSystem),
    title: 'Guide de style - Calma WorkSpace',
  },
  {
    path: '**',
    loadComponent: () => import('./pages/not-found/not-found').then((m) => m.NotFound),
    title: 'Page introuvable - Calma WorkSpace',
  },
];
//complete