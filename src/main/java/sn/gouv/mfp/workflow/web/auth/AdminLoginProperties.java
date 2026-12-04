package sn.gouv.mfp.workflow.web.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Identifiants et émetteur du compte de démonstration, configurés hors du code. */
@ConfigurationProperties(prefix = "admin.login")
public record AdminLoginProperties(String username, String password, String issuerName, String subject) {
}
