package sn.gouv.mfp.workflow.web.auth;

public class InvalidAdminCredentialsException extends RuntimeException {
    public InvalidAdminCredentialsException() {
        super("Identifiants invalides");
    }
}
