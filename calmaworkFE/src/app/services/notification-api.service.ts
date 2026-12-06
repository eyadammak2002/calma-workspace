import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import {
  NotificationItem,
  NotificationPreferences,
  NotificationStats,
} from '../models/notification.models';
import { API_BASE_URL } from './auth.service';

@Injectable({ providedIn: 'root' })
export class NotificationApiService {
  private readonly http = inject(HttpClient);
  private readonly memberUrl = `${API_BASE_URL}/notifications/me`;
  private readonly managerUrl = `${API_BASE_URL}/gerant/notifications`;

  inbox(): Observable<NotificationItem[]> {
    return this.http.get<NotificationItem[]>(`${this.memberUrl}/inbox`);
  }

  unreadCount(): Observable<number> {
    return this.http.get<number>(`${this.memberUrl}/unread-count`);
  }

  markAllRead(): Observable<void> {
    return this.http.patch<void>(`${this.memberUrl}/read-all`, {});
  }

  markRead(id: number): Observable<void> {
    return this.http.patch<void>(`${this.memberUrl}/${id}/read`, {});
  }

  preferences(): Observable<NotificationPreferences> {
    return this.http.get<NotificationPreferences>(`${this.memberUrl}/preferences`);
  }

  updatePreferences(preferences: NotificationPreferences): Observable<NotificationPreferences> {
    return this.http.put<NotificationPreferences>(`${this.memberUrl}/preferences`, preferences);
  }

  managerStats(): Observable<NotificationStats> {
    return this.http.get<NotificationStats>(`${this.managerUrl}/stats`);
  }

  managerNotifications(status = ''): Observable<NotificationItem[]> {
    let params = new HttpParams();
    if (status) params = params.set('status', status);
    return this.http.get<NotificationItem[]>(this.managerUrl, { params });
  }

  retry(id: number): Observable<NotificationItem> {
    return this.http.post<NotificationItem>(`${this.managerUrl}/${id}/retry`, {});
  }
}
