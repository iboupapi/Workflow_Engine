package sn.gouv.mfp.workflow.web.dev;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Preuve du prérequis de développement (SEC-08) : l'endpoint de jetons, monté en profil
 * {@code dev}, émet des jetons réellement acceptés par la chaîne de sécurité, et le CORS
 * ouvre l'origine de la console.
 * <p>
 * Le profil {@code dev} charge {@code application-dev.yml} (émetteur HMAC) ; le secret vient
 * de {@code TEST_ISSUER_SECRET} — jamais en dur dans un fichier.
 */
@SpringBootTest(properties = {
    "TEST_ISSUER_SECRET=jeton-test-local-32-octets-min!!",
    "auth.admin.subjects=test:admin",
    "auth.admin.allowed-issuers=test",
    "admin.login.username=admin",
    "admin.login.password=Admin123!",
    "admin.login.issuer-name=test",
    "admin.login.subject=admin"
})
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "migrate"})
class DevTokenEndpointTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    /**
     * Un jeton par rôle moteur réellement déclaré par l'émetteur de développement. La liste
     * est fermée et suit les owners des deux circuits servis en dev : {@code E_SERVICE_DEMANDE}
     * puis {@code GIRAFE_ACTES} v8 (chaîne ministérielle complète). Ajouter un rôle sans
     * étape dans un circuit rend sa bannette définitivement vide.
     */
    @Test
    void tokens_shouldIssueOnePerDeclaredRole() throws Exception {
        mockMvc.perform(get("/api/dev/tokens"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].role", containsInAnyOrder(
                        "CITOYEN",
                        "CHEF_DIVISION",
                        "AGENT_TRAITEMENT",
                        "DLEC",
                        "DGFP",
                        "SG",
                        "AGENT_BUREAU",
                        "CHEF_BUREAU",
                        "S_VISA",
                        "DS",
                        "DPR",
                        "DPB",
                        "SG_CABINET",
                        "MINISTRE",
                        "SGG",
                        "NUMEROTEUR")))
                .andExpect(jsonPath("$[0].role").isNotEmpty())
                .andExpect(jsonPath("$[0].token").isNotEmpty())
                .andExpect(jsonPath("$[0].subject").isNotEmpty())
                .andExpect(jsonPath("$[0].identity").value(org.hamcrest.Matchers.containsString(":dev-")));
    }

    @Test
    void issuedToken_shouldBeAcceptedByTheApi() throws Exception {
        String body = mockMvc.perform(get("/api/dev/tokens/CITOYEN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CITOYEN"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String token = objectMapper.readTree(body).get("token").asText();

        mockMvc.perform(get("/api/instances")
                        .param("view", "MINE")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void adminConsoleRequiresAdminIdentityAndKeepsAdminAccess() throws Exception {
        String login = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Admin123!\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String adminToken = objectMapper.readTree(login).get("token").asText();

        mockMvc.perform(get("/api/admin/workflows")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/request-types")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        String citizen = mockMvc.perform(get("/api/dev/tokens/CITOYEN"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String citizenToken = objectMapper.readTree(citizen).get("token").asText();
        mockMvc.perform(get("/api/admin/workflows")
                        .header("Authorization", "Bearer " + citizenToken)
                        .header("X-Simulated-Role", "ADMIN"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/request-types")
                        .header("Authorization", "Bearer " + citizenToken)
                        .header("X-Simulated-Role", "ADMIN"))
                .andExpect(status().isForbidden());
    }

    @Test
    void issuedToken_withUnknownRole_shouldBeRefused() throws Exception {
        mockMvc.perform(get("/api/dev/tokens/INCONNU")).andExpect(status().isBadRequest());
    }

    @Test
    void cors_shouldAllowConsoleOrigin() throws Exception {
        mockMvc.perform(options("/api/instances")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    void cors_shouldAllowAdminMetadataPatch() throws Exception {
        mockMvc.perform(options("/api/admin/request-types/00000000-0000-0000-0000-000000000000")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "PATCH"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("PATCH")));
    }
}
