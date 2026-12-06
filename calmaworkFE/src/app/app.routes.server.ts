import { RenderMode, ServerRoute } from '@angular/ssr';

/**
 * Application déployée en SPA statique (Vercel) : la session vit dans le navigateur (localStorage),
 * toutes les pages sont donc rendues côté client.
 */
export const serverRoutes: ServerRoute[] = [
  { path: '**', renderMode: RenderMode.Client },
];
