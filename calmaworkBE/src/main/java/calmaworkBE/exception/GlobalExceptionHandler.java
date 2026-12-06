package calmaworkBE.exception;

import calmaworkBE.dto.ApiError;
import calmaworkBE.dto.ApiError.FieldError;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 400 : validation Jakarta, liste des erreurs par champ. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<FieldError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new FieldError(e.getField(), e.getDefaultMessage()))
                .sorted(Comparator.comparing(FieldError::field).thenComparing(FieldError::message))
                .toList();
        return build(HttpStatus.BAD_REQUEST, "Des champs sont invalides", request, errors);
    }

    /** 400 : JSON illisible ou valeur d'enum inconnue (ex. profil inexistant). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST,
                "Corps de requête invalide (JSON mal formé ou valeur inconnue, par exemple pour le profil)",
                request, List.of());
    }

    /** 409 : email déjà utilisé. */
    @ExceptionHandler(EmailAlreadyUsedException.class)
    public ResponseEntity<ApiError> handleEmailAlreadyUsed(EmailAlreadyUsedException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request,
                List.of(new FieldError("email", "Cet email est déjà utilisé")));
    }

    /** 409 : nom de salle déjà utilisé (US04 / US05). */
    @ExceptionHandler(SalleNomAlreadyUsedException.class)
    public ResponseEntity<ApiError> handleSalleNomAlreadyUsed(SalleNomAlreadyUsedException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request,
                List.of(new FieldError("nom", "Une salle porte déjà ce nom")));
    }

    /** 409 : suppression d'une salle ayant des réservations (US05) ; le message suggère la désactivation. */
    @ExceptionHandler(SalleHasReservationsException.class)
    public ResponseEntity<ApiError> handleSalleHasReservations(SalleHasReservationsException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request, List.of());
    }

    /** 409 : suppression d'un inscrit ayant un historique ; le message suggère la désactivation. */
    @ExceptionHandler(InscritHasHistoryException.class)
    public ResponseEntity<ApiError> handleInscritHasHistory(InscritHasHistoryException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request, List.of());
    }

    /** 409 : créneau déjà réservé (chevauchement ou temps de battement non respecté, US09). */
    @ExceptionHandler(ReservationConflictException.class)
    public ResponseEntity<ApiError> handleReservationConflict(ReservationConflictException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request, List.of());
    }

    /** 409 : décision sur une autorisation déjà traitée (US2). */
    @ExceptionHandler(DejaTraiteeException.class)
    public ResponseEntity<ApiError> handleDejaTraitee(DejaTraiteeException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request, List.of());
    }

    /** 410 : lien d'autorisation parentale expiré (US2). */
    @ExceptionHandler(TokenExpireException.class)
    public ResponseEntity<ApiError> handleTokenExpire(TokenExpireException ex, HttpServletRequest request) {
        return build(HttpStatus.GONE, ex.getMessage(), request, List.of());
    }

    /** 400 : règle métier non respectée, avec les erreurs par champ. */
    @ExceptionHandler(BusinessValidationException.class)
    public ResponseEntity<ApiError> handleBusinessValidation(BusinessValidationException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), request, ex.getFieldErrors());
    }

    /** 400 : rôle d'agent invalide (garde-fou du service). */
    @ExceptionHandler(InvalidAgentRoleException.class)
    public ResponseEntity<ApiError> handleInvalidAgentRole(InvalidAgentRoleException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), request,
                List.of(new FieldError("role", ex.getMessage())));
    }

    /** 400 : paramètre d'URL mal typé (ex. id non numérique). */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "Paramètre invalide : " + ex.getName(), request, List.of());
    }

    /** 404 : ressource introuvable. */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), request, List.of());
    }

    /** 401 : identifiants invalides (message générique, pas d'énumération de comptes). */
    @ExceptionHandler({InvalidCredentialsException.class, AuthenticationException.class})
    public ResponseEntity<ApiError> handleUnauthorized(RuntimeException ex, HttpServletRequest request) {
        String message = ex instanceof InvalidCredentialsException
                ? ex.getMessage() : "Authentification requise ou token invalide";
        return build(HttpStatus.UNAUTHORIZED, message, request, List.of());
    }

    /**
     * 403 : accès refusé par @PreAuthorize (US03). Sans ce handler, le filet de sécurité ci-dessous
     * transformerait le refus en 500.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return build(HttpStatus.FORBIDDEN, "Accès refusé", request, List.of());
    }

    /** Filet de sécurité : 404/405/415... de Spring MVC gardent leur statut, le reste est une 500 sans fuite de détails. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        if (ex instanceof ErrorResponse errorResponse) {
            HttpStatusCode code = errorResponse.getStatusCode();
            HttpStatus status = HttpStatus.resolve(code.value());
            if (status != null && status.is4xxClientError()) {
                return build(status, errorResponse.getBody().getDetail(), request, List.of());
            }
        }
        log.error("Erreur inattendue sur {}", request.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Une erreur interne est survenue", request, List.of());
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message, HttpServletRequest request,
                                           List<FieldError> fieldErrors) {
        ApiError body = new ApiError(LocalDateTime.now(), status.value(), status.getReasonPhrase(),
                message, request.getRequestURI(), fieldErrors);
        return ResponseEntity.status(status).body(body);
    }
}
