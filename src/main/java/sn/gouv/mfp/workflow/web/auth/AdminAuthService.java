package sn.gouv.mfp.workflow.web.auth;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import sn.gouv.mfp.workflow.web.security.JwtProperties;

@Service
@Profile("dev")
public class AdminAuthService {

    private static final long TOKEN_LIFETIME_SECONDS = 3600;
    private final AdminLoginProperties login;
    private final JwtProperties jwt;

    public AdminAuthService(AdminLoginProperties login, JwtProperties jwt) {
        this.login = login;
        this.jwt = jwt;
    }

    public LoginResponse login(String username, String password) {
        if (!matches(login.username(), username) || !matches(login.password(), password)) {
            throw new InvalidAdminCredentialsException();
        }
        JwtProperties.IssuerProperties issuer = jwt.issuers() == null
                ? null : jwt.issuers().get(login.issuerName());
        if (issuer == null || issuer.hmacSecret() == null || issuer.hmacSecret().isBlank()) {
            throw new AdminLoginConfigurationException(
                    "Authentification indisponible : configurez l’émetteur JWT de démonstration.");
        }
        byte[] signingKey = issuer.hmacSecret().getBytes(StandardCharsets.UTF_8);
        if (signingKey.length < 32) {
            throw new AdminLoginConfigurationException(
                    "TEST_ISSUER_SECRET doit contenir au moins 32 octets UTF-8 pour signer un JWT HS256.");
        }
        Instant now = Instant.now();
        try {
            String rolesClaim = issuer.rolesClaim() == null || issuer.rolesClaim().isBlank()
                    ? "roles" : issuer.rolesClaim();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(issuer.issuer())
                    .audience(issuer.audience())
                    .subject(login.subject())
                    .claim(rolesClaim, List.of())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(TOKEN_LIFETIME_SECONDS)))
                    .build();
            SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            signed.sign(new MACSigner(signingKey));
            return new LoginResponse(signed.serialize(), new User(login.username(), "ROLE_ADMIN"));
        } catch (Exception exception) {
            throw new IllegalStateException("Impossible de signer le jeton de session.", exception);
        }
    }

    private static boolean matches(String expected, String actual) {
        if (expected == null || actual == null) return false;
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    public record LoginResponse(String token, User user) {}
    public record User(String username, String role) {}
}
