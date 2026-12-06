package calmaworkBE.controller;

import calmaworkBE.dto.SubscriptionPaymentConfirmRequest;
import calmaworkBE.dto.SubscriptionPaymentResponse;
import calmaworkBE.security.AuthenticatedUser;
import calmaworkBE.service.impl.SubscriptionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/paiements/abonnements")
@PreAuthorize("hasRole('AGENT_PAIEMENT')")
@RequiredArgsConstructor
public class PaiementAbonnementController {
    private final SubscriptionService subscriptionService;

    @GetMapping("/a-confirmer")
    public List<SubscriptionPaymentResponse> aConfirmer() {
        return subscriptionService.paiementsAConfirmer();
    }

    @GetMapping("/historique")
    public List<SubscriptionPaymentResponse> historique() {
        return subscriptionService.historiquePaiements();
    }

    @GetMapping("/stats")
    public calmaworkBE.dto.AgentAbonnementStatsResponse stats() {
        return subscriptionService.statistiquesAgent();
    }

    @PostMapping("/{id}/confirmer")
    public SubscriptionPaymentResponse confirmer(@AuthenticationPrincipal AuthenticatedUser agent,
                                                 @PathVariable Long id,
                                                 @Valid @RequestBody SubscriptionPaymentConfirmRequest request) {
        return subscriptionService.confirmerPaiement(agent.email(), id, request.method());
    }

    @PostMapping("/{id}/echec")
    public SubscriptionPaymentResponse echec(@AuthenticationPrincipal AuthenticatedUser agent,
                                             @PathVariable Long id) {
        return subscriptionService.marquerEchec(agent.email(), id);
    }
}
