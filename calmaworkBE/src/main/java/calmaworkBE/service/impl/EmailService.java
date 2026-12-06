package calmaworkBE.service.impl;

import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.AutorisationParentale;
import calmaworkBE.entities.Reservation;
import calmaworkBE.entities.User;
import calmaworkBE.entities.UserSubscription;
import calmaworkBE.entities.enums.NotificationType;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * US2 : e-mails du processus d'autorisation parentale, envoyés par SMTP (spring.mail.*).
 * Un échec d'envoi est journalisé sans annuler l'opération métier ; sans SMTP configuré, l'e-mail est seulement
 * journalisé et signalé comme non envoyé.
 */
@Service
@Slf4j
public class EmailService {

    private static final DateTimeFormatter DATE_FR = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH);
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter EXPIRATION = DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH:mm", Locale.FRENCH);

    private final ObjectProvider<JavaMailSender> mailSender;

    @Value("${calma.frontend.base-url:http://localhost:4200}")
    private String frontendBaseUrl;

    /** Adresse d'expédition : CALMA_MAIL_FROM (ex. expéditeur validé chez Brevo), sinon le compte SMTP. */
    @Value("${calma.mail.from:${spring.mail.username:}}")
    private String expediteur;

    @Value("${calma.notifications.location-label:Calma WorkSpace}")
    private String emplacement;

    private final UserRepository userRepository;
    private final CheckInQrTokenService qrTokenService;

    @Value("${calma.checkin.qr-token-expiration-hours:24}")
    private int qrTokenExpirationHours;

    public EmailService(ObjectProvider<JavaMailSender> mailSender, UserRepository userRepository,
                        CheckInQrTokenService qrTokenService) {
        this.mailSender = mailSender;
        this.userRepository = userRepository;
        this.qrTokenService = qrTokenService;
    }

    /** Demande initiale au parent, avec les deux actions (chacune mène à une page de confirmation explicite). */
    public void envoyerDemande(AutorisationParentale a) {
        envoyer(a.getEmailParent(), "Autorisation requise pour la réservation de " + eleve(a), """
                <p>Bonjour,</p>
                <p><strong>%s</strong> souhaite réserver une salle chez Calma WorkSpace. Votre accord est nécessaire
                pour que la réservation soit confirmée.</p>
                %s
                %s
                <p style="color:#6b7280;font-size:13px">Ce lien est personnel et utilisable une seule fois. Il expire le %s.
                L'ouverture du lien ne vaut pas accord : une confirmation vous sera demandée.</p>
                """.formatted(esc(eleve(a)), recap(a.getReservation()), boutons(a), a.getTokenExpiration().format(EXPIRATION)));
    }

    /** Invitation : le parent choisit son mot de passe pour suivre les activités de son enfant. */
    public void envoyerInvitationParent(calmaworkBE.entities.ParentInvitation inv) {
        String eleve = inv.getEleve().getPrenom() + " " + inv.getEleve().getNom();
        String lien = frontendBaseUrl + "/parent/inscription/" + inv.getToken();
        envoyer(inv.getEmailParent(), eleve + " vous invite à rejoindre Calma WorkSpace", """
                <p>Bonjour,</p>
                <p><strong>%s</strong> vient de créer un compte Calma WorkSpace et vous a indiqué comme parent ou tuteur légal.</p>
                <p>Choisissez le mot de passe de votre compte pour contrôler les activités de votre enfant
                et accepter ou refuser ses demandes de réservation.</p>
                <p style="margin:24px 0"><a href="%s" style="background:#1e3a5f;color:#fff;padding:12px 20px;border-radius:8px;text-decoration:none;font-weight:600">Choisir mon mot de passe</a></p>
                <p style="color:#6b7280;font-size:13px">Ce lien est personnel et expire le %s.</p>
                """.formatted(esc(eleve), lien, inv.getExpiration().format(EXPIRATION)));
    }

    /** Le parent possède déjà un compte : on l'informe simplement de la nouvelle liaison. */
    public void envoyerLiaisonParent(User eleve, String emailParent) {
        String nom = eleve.getPrenom() + " " + eleve.getNom();
        envoyer(emailParent, nom + " est maintenant lié à votre compte Calma WorkSpace", """
                <p>Bonjour,</p>
                <p><strong>%s</strong> vous a indiqué comme parent ou tuteur légal. Ses demandes de réservation apparaîtront dans votre espace parent.</p>
                <p style="margin:24px 0"><a href="%s" style="background:#1e3a5f;color:#fff;padding:12px 20px;border-radius:8px;text-decoration:none;font-weight:600">Ouvrir mon espace parent</a></p>
                """.formatted(esc(nom), espaceParentUrl()));
    }

    private String espaceParentUrl() {
        return frontendBaseUrl + "/login?returnUrl=/parent/autorisations";
    }

    /** Rappel au parent lorsque la demande est toujours sans réponse. */
    public void envoyerRappel(AutorisationParentale a) {
        envoyer(a.getEmailParent(), "Rappel : autorisation en attente pour " + eleve(a), """
                <p>Bonjour,</p>
                <p>La demande de réservation de <strong>%s</strong> attend toujours votre réponse.</p>
                %s
                %s
                <p style="color:#6b7280;font-size:13px">Sans réponse avant le %s, la demande expirera et le créneau sera libéré.</p>
                """.formatted(esc(eleve(a)), recap(a.getReservation()), boutons(a), a.getTokenExpiration().format(EXPIRATION)));
    }

    /** Informe l'élève (et le parent si nécessaire) de l'issue de la demande. */
    public void notifierIssue(AutorisationParentale a) {
        Reservation r = a.getReservation();
        String emailEleve = r.getUser().getEmail();
        String recap = recap(r);
        switch (a.getStatut()) {
            case APPROUVEE -> {
                // L'élève reçoit sa confirmation (e-mail + notification) via ReservationNotificationService
                envoyer(a.getEmailParent(), "Réservation de " + eleve(a) + " confirmée", """
                        <p>Bonjour,</p><p>Merci pour votre réponse. La réservation de <strong>%s</strong> est confirmée.</p>%s
                        """.formatted(esc(eleve(a)), recap));
            }

            case REFUSEE -> envoyer(emailEleve, "Votre demande de réservation a été refusée", """
                    <p>Bonjour,</p><p>Votre parent a refusé cette demande. Le créneau a été libéré.</p>%s
                    """.formatted(recap));
            case CRENEAU_INDISPONIBLE -> {
                String corps = """
                        <p>Bonjour,</p><p>L'accord parental a bien été reçu, mais le créneau n'est plus disponible :
                        la réservation n'a pas pu être confirmée. Une nouvelle demande peut être faite pour un autre créneau.</p>%s
                        """.formatted(recap);
                envoyer(emailEleve, "Créneau indisponible : réservation non confirmée", corps);
                envoyer(a.getEmailParent(), "Créneau indisponible pour la réservation de " + eleve(a), corps);
            }
            case EXPIREE -> {
                String corps = """
                        <p>Bonjour,</p><p>La demande d'autorisation est restée sans réponse dans le délai prévu.
                        Elle a expiré et le créneau a été libéré.</p>%s
                        """.formatted(recap);
                envoyer(emailEleve, "Demande de réservation expirée", corps);
                envoyer(a.getEmailParent(), "Demande d'autorisation expirée pour " + eleve(a), corps);
            }
            default -> { }
        }
    }

    public void notifierPaiementAbonnement(UserSubscription subscription, boolean paid) {
        String subject = paid ? "Votre abonnement Calma WorkSpace est actif" : "Paiement de votre abonnement à confirmer";
        String message = paid
                ? "Votre paiement a été confirmé par notre agent. Votre formule « %s » est active jusqu’au %s."
                    .formatted(esc(subscription.getPlanName()), subscription.getCurrentPeriodEnd().format(EXPIRATION))
                : "Le paiement de votre formule « %s » n’a pas été confirmé. Contactez l’agent de paiement pour régulariser votre situation."
                    .formatted(esc(subscription.getPlanName()));
        envoyer(subscription.getUser().getEmail(), subject, "<p>Bonjour,</p><p>" + message + "</p>");
    }

    public void notifierRappelRenouvellement(UserSubscription subscription) {
        envoyer(subscription.getUser().getEmail(), "Votre abonnement arrive à échéance", """
                <p>Bonjour,</p>
                <p>Votre formule « %s » arrive à échéance le <strong>%s</strong>.
                Le renouvellement est manuel : veuillez régler la prochaine période auprès de l’agent de paiement.</p>
                """.formatted(esc(subscription.getPlanName()), subscription.getCurrentPeriodEnd().format(EXPIRATION)));
    }

    public void notifierAnnulation(UserSubscription subscription) {
        envoyer(subscription.getUser().getEmail(), "Annulation de votre abonnement Calma WorkSpace", """
                <p>Bonjour,</p>
                <p>Votre abonnement « %s » est programmé pour ne pas être renouvelé. Vos avantages restent disponibles jusqu’au %s.</p>
                """.formatted(esc(subscription.getPlanName()),
                subscription.getCurrentPeriodEnd() == null ? "la fin de la période" : subscription.getCurrentPeriodEnd().format(EXPIRATION)));
    }

    public boolean envoyerNotificationReservation(Reservation reservation, NotificationType type,
                                                 String emplacementConfigure, int minutesBeforeStart) {
        String detailsUrl = frontendBaseUrl + "/mes-reservations#reservation-" + reservation.getId();
        String lieu = esc(emplacementConfigure == null || emplacementConfigure.isBlank()
                ? emplacement : emplacementConfigure);
        String room = esc(reservation.getSalle().getNom());
        String date = reservation.getDateDebut().format(DATE_FR);
        String start = reservation.getDateDebut().format(HH_MM);
        String end = reservation.getDateFin().format(HH_MM);
        String subject;
        String body;
        byte[] qr = null;
        switch (type) {
            case RESERVATION_CONFIRMATION -> {
                subject = "Votre réservation Calma WorkSpace est confirmée";
                body = """
                        <p>Bonjour %s,</p>
                        <p>Votre réservation est confirmée.</p>
                        %s
                        <p>Salle : <strong>%s</strong><br>
                        Emplacement : <strong>%s</strong><br>
                        Référence : <strong>RES-%d</strong><br>
                        Statut : <strong>%s</strong><br>
                        Montant : <strong>%s</strong></p>
                        <p><a href="%s">Consulter mes réservations</a></p>
                        """.formatted(esc(nomComplet(reservation)), recap(reservation), room,
                        lieu, reservation.getId(), reservation.getStatut().name(),
                        reservation.getMontantTotal() == null ? "Non défini" : reservation.getMontantTotal() + " TND",
                        detailsUrl);
            }
            case RESERVATION_PENDING_PARENT -> {
                subject = "Réservation en attente de validation de votre parent";
                body = """
                        <p>Bonjour %s,</p>
                        <p>Votre demande de réservation a bien été enregistrée. Elle est <strong>en attente de validation de %s</strong> :
                        le créneau est retenu jusqu'à sa réponse et vous recevrez une confirmation dès qu'il aura accepté.</p>
                        %s
                        <p>Salle : <strong>%s</strong><br>Référence : <strong>RES-%d</strong></p>
                        """.formatted(esc(nomComplet(reservation)), esc(ReservationNotificationService.emailParentNom(
                                userRepository, reservation.getUser().getEmailParent())),
                        recap(reservation), room, reservation.getId());
            }
            case RESERVATION_REMINDER_24H, RESERVATION_REMINDER_2H, RESERVATION_REMINDER_30M -> {
                qr = qrPng(reservation);
                String delai = formaterDelai(minutesBeforeStart);
                subject = "Rappel : votre séance approche";
                body = """
                        <p>Bonjour %s,</p>
                        <p>Votre séance commence dans <strong>%s</strong>.</p>
                        <p>Salle : <strong>%s</strong><br>
                        Date : <strong>%s</strong><br>
                        Horaire : <strong>%s – %s</strong><br>
                        Emplacement : <strong>%s</strong><br>
                        Référence : <strong>RES-%d</strong></p>
                        <p>Présentez ce QR Code à l'agent de suivi à votre arrivée pour valider votre présence :</p>
                        <p style="text-align:center"><img src="cid:qr" alt="QR Code de la réservation" width="220" height="220"></p>
                        <p><a href="%s">Consulter les détails de votre réservation</a></p>
                        """.formatted(esc(nomComplet(reservation)), delai, room, date, start, end,
                        lieu, reservation.getId(), detailsUrl);
            }
            case RESERVATION_MODIFIED -> {
                subject = "Votre réservation a été modifiée";
                body = """
                        <p>Bonjour %s,</p><p>Votre réservation a été modifiée. Voici le nouveau créneau :</p>
                        %s<p>Emplacement : <strong>%s</strong></p>
                        <p><a href="%s">Consulter mes réservations</a></p>
                        """.formatted(esc(nomComplet(reservation)), recap(reservation), lieu, detailsUrl);
            }
            case RESERVATION_CANCELLED -> {
                subject = "Votre réservation a été annulée";
                body = """
                        <p>Bonjour %s,</p><p>Votre réservation a été annulée.</p>
                        %s<p>Référence : <strong>RES-%d</strong></p>
                        <p><a href="%s">Consulter mes réservations</a></p>
                        """.formatted(esc(nomComplet(reservation)), recap(reservation), reservation.getId(), detailsUrl);
            }
            default -> throw new IllegalArgumentException("Type de notification non pris en charge : " + type);
        }
        return envoyer(reservation.getUser().getEmail(), subject, body, qr);
    }

    /** QR Code de check-in : même jeton signé que celui affiché dans « Mes réservations ». */
    private byte[] qrPng(Reservation reservation) {
        try {
            return QrCodeImage.png(qrTokenService.tokenFor(reservation, qrTokenExpirationHours), 280);
        } catch (Exception e) {
            log.warn("[EMAIL] QR Code non généré pour la réservation {} : {}", reservation.getId(), e.getMessage());
            return null;
        }
    }

    private boolean envoyer(String destinataire, String sujet, String contenu) {
        return envoyer(destinataire, sujet, contenu, null);
    }

    private boolean envoyer(String destinataire, String sujet, String contenu, byte[] qr) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null || expediteur.isBlank()) {
            log.warn("[EMAIL NON ENVOYÉ : SMTP non configuré] À : {} | Objet : {}", destinataire, sujet);
            return false;
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, qr != null, "UTF-8");
            helper.setFrom(expediteur, "Calma WorkSpace");
            helper.setTo(destinataire);
            helper.setSubject(sujet);
            helper.setText(gabarit(contenu), true);
            if (qr != null) {
                helper.addInline("qr", new org.springframework.core.io.ByteArrayResource(qr), "image/png");
            }
            sender.send(message);
            log.info("[EMAIL] Envoyé à {} : {}", destinataire, sujet);
            return true;
        } catch (Exception e) {
            log.error("[EMAIL] Échec de l'envoi à {} ({}) : {}", destinataire, sujet, e.getMessage());
            return false;
        }
    }

    private String boutons(AutorisationParentale a) {
        String base = frontendBaseUrl + "/autorisation/" + a.getToken();
        return """
                <p style="margin:24px 0">
                  <a href="%s?action=APPROUVEE" style="background:#16a34a;color:#fff;padding:12px 20px;border-radius:8px;text-decoration:none;font-weight:600;margin-right:8px">Accepter la réservation</a>
                  <a href="%s?action=REFUSEE" style="background:#dc2626;color:#fff;padding:12px 20px;border-radius:8px;text-decoration:none;font-weight:600">Refuser la réservation</a>
                </p>
                <p style="font-size:14px">Vous préférez gérer vos demandes dans l'application ?
                <a href="%s">Ouvrir mon espace parent</a></p>
                """.formatted(base, base, espaceParentUrl());
    }

    private static String recap(Reservation r) {
        return """
                <table style="border-collapse:collapse;margin:16px 0;font-size:14px">
                  <tr><td style="padding:4px 16px 4px 0;color:#6b7280">Élève</td><td><strong>%s</strong></td></tr>
                  <tr><td style="padding:4px 16px 4px 0;color:#6b7280">Salle</td><td>%s</td></tr>
                  <tr><td style="padding:4px 16px 4px 0;color:#6b7280">Date</td><td>%s</td></tr>
                  <tr><td style="padding:4px 16px 4px 0;color:#6b7280">Horaire</td><td>%s – %s</td></tr>
                </table>
                """.formatted(
                esc(r.getUser().getPrenom() + " " + r.getUser().getNom()),
                esc(r.getSalle().getNom()),
                r.getDateDebut().format(DATE_FR),
                r.getDateDebut().format(HH_MM),
                r.getDateFin().format(HH_MM));
    }

    private static String eleve(AutorisationParentale a) {
        return a.getReservation().getUser().getPrenom() + " " + a.getReservation().getUser().getNom();
    }

    private static String nomComplet(Reservation r) {
        return r.getUser().getPrenom() + " " + r.getUser().getNom();
    }

    static String formaterDelai(int minutes) {
        if (minutes % 1440 == 0) return minutes / 1440 + (minutes == 1440 ? " heure" : " heures");
        if (minutes % 60 == 0) return minutes / 60 + (minutes == 60 ? " heure" : " heures");
        return minutes + (minutes == 1 ? " minute" : " minutes");
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s);
    }

    private static String gabarit(String contenu) {
        return """
                <div style="font-family:Arial,sans-serif;max-width:560px;margin:auto;color:#1f2937">
                  <h2 style="color:#1e3a5f">Calma WorkSpace</h2>
                  %s
                  <hr style="border:none;border-top:1px solid #e5e7eb;margin-top:24px">
                  <p style="color:#9ca3af;font-size:12px">Cet e-mail a été envoyé automatiquement, merci de ne pas y répondre.</p>
                </div>
                """.formatted(contenu);
    }
}
