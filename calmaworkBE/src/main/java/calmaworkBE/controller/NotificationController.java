package calmaworkBE.controller;

import calmaworkBE.dto.NotificationPreferencesRequest;
import calmaworkBE.dto.NotificationPreferencesResponse;
import calmaworkBE.dto.NotificationResponse;
import calmaworkBE.security.AuthenticatedUser;
import calmaworkBE.service.impl.NotificationCenterService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/notifications/me")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class NotificationController {
    private final NotificationCenterService notificationService;

    @GetMapping("/inbox")
    public List<NotificationResponse> inbox(@AuthenticationPrincipal AuthenticatedUser user) {
        return notificationService.inbox(user.email());
    }

    @GetMapping("/unread-count")
    public long unreadCount(@AuthenticationPrincipal AuthenticatedUser user) {
        return notificationService.unreadCount(user.email());
    }

    @PatchMapping("/read-all")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void marquerToutesLues(@AuthenticationPrincipal AuthenticatedUser user) {
        notificationService.marquerToutesLues(user.email());
    }

    @PatchMapping("/{id}/read")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void marquerLue(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        notificationService.marquerLue(user.email(), id);
    }

    @GetMapping("/preferences")
    public NotificationPreferencesResponse preferences(@AuthenticationPrincipal AuthenticatedUser user) {
        return notificationService.preferences(user.email());
    }

    @PutMapping("/preferences")
    public NotificationPreferencesResponse modifierPreferences(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody NotificationPreferencesRequest request) {
        return notificationService.modifierPreferences(user.email(), request);
    }
}
