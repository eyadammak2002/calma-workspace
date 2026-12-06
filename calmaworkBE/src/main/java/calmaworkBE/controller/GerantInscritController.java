package calmaworkBE.controller;

import calmaworkBE.dto.InscritResponse;
import calmaworkBE.dto.UpdateAgentStatusRequest;
import calmaworkBE.dto.UpdateInscritRequest;
import calmaworkBE.entities.enums.Profil;
import calmaworkBE.service.impl.InscritAdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Gestion des inscrits par le gérant : liste (filtrable par profil), modification, activation, suppression. */
@RestController
@RequestMapping("/api/gerant/inscrits")
@PreAuthorize("hasRole('GERANT')")
@RequiredArgsConstructor
public class GerantInscritController {

    private final InscritAdminService service;

    @GetMapping
    public List<InscritResponse> list(@RequestParam(required = false) Profil profil) {
        return service.lister(profil);
    }

    @PutMapping("/{id}")
    public InscritResponse update(@PathVariable Long id, @Valid @RequestBody UpdateInscritRequest request) {
        return service.modifier(id, request);
    }

    @PatchMapping("/{id}")
    public InscritResponse updateStatus(@PathVariable Long id, @Valid @RequestBody UpdateAgentStatusRequest request) {
        return service.setActif(id, request.actif());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.supprimer(id);
        return ResponseEntity.noContent().build();
    }
}
