package sn.gouv.mfp.workflow.web.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Source de clés {@code public-key-pem} (SEC-DEV-GUARD, profils hors HMAC) : la clé
 * publique PEM est décodée en clé RSA utilisable pour vérifier une signature RS256.
 */
class PublicKeyPemTest {

    @Test
    void pemPublicKey_decodesRs256SignedToken() throws Exception {
        KeyPair pair = keyPair();
        String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'})
                        .encodeToString(pair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";

        RSAPublicKey key = JwtAuthConfig.rsaPublicKey("agents", pem);
        assertThat(key.getModulus()).isEqualTo(((RSAPublicKey) pair.getPublic()).getModulus());

        SignedJWT token = new SignedJWT(
                new JWSHeader(JWSAlgorithm.RS256),
                new JWTClaimsSet.Builder()
                        .issuer("https://agents.mfp.local")
                        .audience("workflow-api")
                        .subject("dupont")
                        .issueTime(new Date())
                        .expirationTime(new Date(System.currentTimeMillis() + 300_000))
                        .build());
        token.sign(new RSASSASigner((RSAPrivateKey) pair.getPrivate()));

        Jwt decoded = NimbusJwtDecoder.withPublicKey(key).build().decode(token.serialize());
        assertThat(decoded.getSubject()).isEqualTo("dupont");
    }

    @Test
    void pemHeadersAndWhitespace_areOptional() throws Exception {
        KeyPair pair = keyPair();
        String body = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());

        assertThat(JwtAuthConfig.rsaPublicKey("agents", body).getModulus())
                .isEqualTo(((RSAPublicKey) pair.getPublic()).getModulus());
        assertThat(JwtAuthConfig.rsaPublicKey("agents", "  " + body + "  ").getModulus())
                .isEqualTo(((RSAPublicKey) pair.getPublic()).getModulus());
    }

    @Test
    void invalidPem_isRefusedWithTheIssuerName() {
        assertThatThrownBy(() -> JwtAuthConfig.rsaPublicKey("agents", "pas-une-cle"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("agents")
                .hasMessageContaining("clé publique PEM invalide");
    }

    private static KeyPair keyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        assertThat(pair).isNotNull();
        assertThat(List.of(pair.getPublic().getAlgorithm())).contains("RSA");
        return pair;
    }
}
