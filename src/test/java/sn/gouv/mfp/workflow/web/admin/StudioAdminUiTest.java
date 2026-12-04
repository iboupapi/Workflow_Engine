package sn.gouv.mfp.workflow.web.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.web.JwtTestTokens;

/** Parcours d’intégration des vues API alimentant le Studio d’administration. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
    "auth.jwt.issuers.test.issuer=https://test.mfp.local",
    "auth.jwt.issuers.test.audience=workflow-api",
    "auth.jwt.issuers.test.hmac-secret=jeton-test-local-32-octets-min!!",
    "auth.jwt.issuers.test.roles-claim=roles",
    "auth.admin.subjects=test:admin-01",
    "auth.admin.allowed-issuers=test"
})
class StudioAdminUiTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void adminCanLoadDashboardAndCatalogWhileOtherUsersAreRejected() throws Exception {
        String admin = "Bearer " + JwtTestTokens.signed("admin-01", List.of());
        String agent = "Bearer " + JwtTestTokens.signed("agent-01", List.of("AGENT_BUREAU"));

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publishedWorkflowCount").isNumber())
                .andExpect(jsonPath("$.transitionSuccessRate").doesNotExist())
                .andExpect(jsonPath("$.transitionSuccessRateNote").isNotEmpty());
        mockMvc.perform(get("/api/admin/categories").header("Authorization", admin))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/categories")
                        .header("Authorization", admin)
                        .contentType("application/json")
                        .content("{\"code\":\"TEST_STUDIO\",\"label\":\"Catégorie studio\",\"description\":\"Test\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("TEST_STUDIO"));
        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", agent))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/dashboard"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void studioCanPublishYamlThroughProtectedAdministrationApi() throws Exception {
        String admin = "Bearer " + JwtTestTokens.signed("admin-01", List.of());
        String yaml = """
                definition:
                  key: "STUDIO_E2E"
                  name: "Circuit créé depuis le studio"
                variables: []
                steps:
                  - key: "DEBUT"
                    type: "START"
                    owners: ["AGENT_BUREAU"]
                  - key: "FIN"
                    type: "END"
                transitions:
                  - source: "DEBUT"
                    action: "VALIDER"
                    target: "FIN"
                """;

        mockMvc.perform(post("/api/admin/workflows/import")
                        .header("Authorization", admin)
                        .contentType("application/x-yaml")
                        .content(yaml))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value("STUDIO_E2E"))
                .andExpect(jsonPath("$.stepCount").value(2));

        mockMvc.perform(get("/api/workflows/STUDIO_E2E")
                        .header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("STUDIO_E2E"));

        mockMvc.perform(post("/api/admin/request-types")
                        .header("Authorization", admin)
                        .contentType("application/json")
                        .content("""
                                {"typeKey":"STUDIO_CATALOGUE","label":"Démarche studio",
                                 "category":"TEST_STUDIO","processingDelayDays":12,
                                 "assignedServiceId":"DGFP","notes":"Pièces à fournir"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.processingDelayDays").value(12))
                .andExpect(jsonPath("$.assignedServiceId").value("DGFP"))
                .andExpect(jsonPath("$.notes").value("Pièces à fournir"));
    }
}
