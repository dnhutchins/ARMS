package edu.virginia.arms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import edu.virginia.arms.dto.request.CampaignCreateRequest;
import edu.virginia.arms.dto.request.CampaignRunCreateRequest;
import edu.virginia.arms.dto.request.SarmConnectorHandshakeRequest;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.SarmSourceConnector;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.enums.CampaignType;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.entity.enums.UserRole;
import edu.virginia.arms.repository.DecisionRepository;
import edu.virginia.arms.repository.RemediationDispatchRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.service.CampaignService;
import edu.virginia.arms.service.ConnectorService;
import edu.virginia.arms.service.UserService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The whole protocol against a stub Source System, with the real schema, security and pages. */
@SpringBootTest(properties = {"arms.base-url=https://arms.test", "arms.intercept.token=idp-token"})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers
class SarmRoundTripIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static final WireMockServer SOURCE = new WireMockServer(options().dynamicPort());

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ConnectorService connectorService;
    @Autowired CampaignService campaignService;
    @Autowired UserService userService;
    @Autowired ScopeItemRepository scopeItems;
    @Autowired DecisionRepository decisions;
    @Autowired RemediationDispatchRepository dispatches;

    private Campaign campaign;
    private CampaignRun run;
    private String certifier;   // ARMS login
    private String certifierId; // what the source calls the same person
    private UUID certifierUserId;
    private String eventToken;

    @BeforeAll
    static void startSource() {
        SOURCE.start();
    }

    @AfterAll
    static void stopSource() {
        SOURCE.stop();
    }

    @BeforeEach
    void establishAndActivate() throws Exception {
        SOURCE.resetAll();
        String unique = UUID.randomUUID().toString().substring(0, 8);
        certifier = "dh-" + unique;
        certifierId = "user:" + certifier;
        certifierUserId = userService.createUser(certifier, "David", null, certifierId, "password",
                Set.of(UserRole.CERTIFIER)).getId();

        SOURCE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/sarm/v1/capabilities").willReturn(okJson("""
                {"schemas":["urn:ietf:params:sarm:api:messages:1.0:Capabilities"],"role":"sourceSystem",
                 "conformanceLevel":2,"supportsAsync":true,"events":["remediation.confirmed"]}""")));
        sourceLists("item-001", "item-002");
        sourceAnswersDecisions(202, "keep_membership");

        SarmConnectorHandshakeRequest registration = new SarmConnectorHandshakeRequest();
        registration.setName("Source " + unique);
        registration.setBaseUrl(SOURCE.baseUrl());
        registration.setBearerToken("source-token");
        SarmSourceConnector connector = connectorService.registerWithHandshake(registration);
        connectorService.confirmHandshake(connector.getId());
        LoggedRequest handshake = SOURCE.findAll(postRequestedFor(urlEqualTo("/sarm/v1/capabilities"))).get(0);
        eventToken = json.readTree(handshake.getBodyAsString()).at("/returnChannel/authorization/token").asText();

        CampaignCreateRequest create = new CampaignCreateRequest();
        create.setName("Campaign " + unique);
        create.setCampaignType(CampaignType.GROUP_ATTESTATION);
        create.setSarmSourceConnectorId(connector.getId());
        campaign = campaignService.createCampaign(create);
        assertThat(connectorService.syncCampaign(campaign.getId())).isEqualTo(2);
        activateNewRun();
    }

    @Test
    void certifierDecidesAndTheSourceConfirmsLater() throws Exception {
        intercept(certifier).andExpect(jsonPath("$.action").value("redirect_required"))
                .andExpect(jsonPath("$.redirectUrl").value("https://arms.test/attest/intercept/" + campaign.getId()));

        for (String page : List.of("/attest", "/attest/bulk", "/intercept/list",
                "/attest/" + item("item-001").getId(), "/attest/intercept/" + campaign.getId())) {
            mvc.perform(get(page).with(asCertifier())).andExpect(status().isOk())
                    .andExpect(content().string(containsString("Jane Doe")));
        }

        // No comment: this used to fail after the source had already accepted the decision.
        decide("item-001", "keep_membership").andExpect(flash().attributeExists("message"));

        JsonNode wire = json.readTree(SOURCE.findAll(postRequestedFor(urlEqualTo("/sarm/v1/Decisions"))).get(0).getBodyAsString());
        assertThat(wire.path("certifierId").asText()).isEqualTo(certifierId);
        assertThat(wire.path("scopeItemId").asText()).isEqualTo("item-001");
        assertThat(wire.toString()).doesNotContain("campaign");
        assertThat(dispatchStatuses()).containsExactly("dispatched");

        String event = """
                {"schemas":["urn:ietf:params:sarm:api:messages:1.0:Event"],"id":"evt-1","type":"remediation.confirmed",
                 "occurredAt":"2026-12-21T00:00:00Z","source":"https://source.test","data":{"scopeItemId":"item-001"}}""";
        sendEvent(event, "wrong-token").andExpect(status().isUnauthorized());
        assertThat(dispatchStatuses()).containsExactly("dispatched");
        sendEvent(event, eventToken).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("accepted"));
        sendEvent(event, eventToken).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("duplicate"));
        assertThat(dispatchStatuses()).containsExactly("confirmed");
    }

    @Test
    void bulkDecidesEveryItemAndTheInterceptClears() throws Exception {
        mvc.perform(post("/attest/bulk").with(asCertifier()).with(csrf())
                .param("itemIds", item("item-001").getId().toString(), item("item-002").getId().toString())
                .param("decision", "keep_membership")).andExpect(flash().attribute("message", "Recorded 2 decisions."));

        intercept(certifier).andExpect(jsonPath("$.action").value("none"));
        assertThat(campaignService.getRun(run.getId()).getDecidedItems()).isEqualTo(2);
    }

    @Test
    void theSameAnswerNextCycleIsANewDecision() throws Exception {
        sourceAnswersDecisions(201, "keep_membership");
        UUID itemId = item("item-001").getId();
        decide("item-001", "keep_membership");
        campaignService.closeRun(run.getId());

        connectorService.syncCampaign(campaign.getId()); // the source lists it again: outstanding once more
        activateNewRun();
        decide("item-001", "keep_membership");

        assertThat(decisions.countByScopeItemId(itemId)).isEqualTo(2);
        assertThat(SOURCE.findAll(postRequestedFor(urlEqualTo("/sarm/v1/Decisions"))).stream()
                .map(r -> readId(r.getBodyAsString())).distinct()).hasSize(2);
    }

    @Test
    void aRefusedDecisionLeavesTheItemPending() throws Exception {
        SOURCE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/sarm/v1/Decisions").willReturn(aResponse().withStatus(409)
                .withBody("{\"schemas\":[\"urn:ietf:params:sarm:api:messages:1.0:Error\"],\"status\":\"409\",\"detail\":\"no\"}")));

        decide("item-001", "keep_membership").andExpect(flash().attributeExists("error"));
        assertThat(item("item-001").isPending()).isTrue();
        assertThat(decisions.countByScopeItemId(item("item-001").getId())).isZero();
    }

    @Test
    void onlyTheAssignedCertifierCanSeeOrDecideAnItem() throws Exception {
        String path = "/attest/" + item("item-001").getId();
        RequestPostProcessor stranger = user("stranger").roles("CERTIFIER");
        mvc.perform(get(path).with(stranger)).andExpect(status().isForbidden());
        mvc.perform(post(path + "/decide").with(stranger).with(csrf()).param("decision", "keep_membership"));
        assertThat(item("item-001").isPending()).isTrue();
        mvc.perform(post(path + "/decide").with(asCertifier()).param("decision", "keep_membership"))
                .andExpect(status().isForbidden()); // no CSRF token
    }

    @Test
    void theInterceptCheckRefusesUnknownCallers() throws Exception {
        mvc.perform(get("/sarm/v1/Intercept/check").param("subject", certifier)).andExpect(status().isUnauthorized());
    }

    @Test
    void anItemTheSourceSendsMalformedIsKeptNotRemoved() {
        // item-002 is still listed, but without decisionOptions this time.
        listResponse(scopeItemJson("item-001", true), scopeItemJson("item-002", false));

        connectorService.syncCampaign(campaign.getId());

        assertThat(item("item-002").isPending()).isTrue();
        assertThat(item("item-002").getDecisionOptions()).isNotEmpty();
    }

    @Test
    void anEventThatCannotBeStoredIsRefusedNotTakenForADuplicate() throws Exception {
        sourceAnswersDecisions(202, "keep_membership");
        decide("item-001", "keep_membership");
        String event = """
                {"schemas":["urn:ietf:params:sarm:api:messages:1.0:Event"],"id":"evt-long","type":"%s",
                 "data":{"scopeItemId":"item-001"}}""";

        sendEvent(event.formatted("x".repeat(256)), eventToken).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.scimType").value("invalidValue"));
        // Nothing was recorded under that id, so a corrected delivery is accepted and applied.
        sendEvent(event.formatted("remediation.confirmed"), eventToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("accepted"));
        assertThat(dispatchStatuses()).containsExactly("confirmed");
    }

    @Test
    void twoLoginsCannotActAsOneCertifier() {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String plain = "plain-" + unique; // no SARM identifier: answers to its username
        userService.createUser(plain, "Plain", null, null, "password", Set.of(UserRole.CERTIFIER));

        // Taking another user's SARM identifier, or the username a user answers to.
        assertThatThrownBy(() -> userService.createUser("copy-" + unique, "Copy", null, certifierId,
                "password", Set.of(UserRole.CERTIFIER))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> userService.createUser("alias-" + unique, "Alias", null, plain,
                "password", Set.of(UserRole.CERTIFIER))).isInstanceOf(IllegalArgumentException.class);
        // A username that another user already answers to as their SARM identifier.
        assertThatThrownBy(() -> userService.createUser(certifierId, "Shadow", null, null,
                "password", Set.of(UserRole.CERTIFIER))).isInstanceOf(IllegalArgumentException.class);

        // Editing a user keeps their own identifier.
        UUID self = certifierUserId;
        userService.updateUser(self, "David", null, certifierId, Set.of(UserRole.CERTIFIER), true);
        assertThatThrownBy(() -> userService.updateUser(self, "David", null, plain, Set.of(UserRole.CERTIFIER), true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void staffPagesRender() throws Exception {
        RequestPostProcessor admin = user("admin").roles("ADMIN", "CAMPAIGN_MANAGER", "AUDITOR", "CERTIFIER");
        String c = "/campaigns/" + campaign.getId();
        for (String page : List.of("/dashboard", "/campaigns", "/campaigns/new", c, c + "/form", c + "/manage-items",
                c + "/create-run", c + "/runs/" + run.getId(), "/campaigns/scope-items/" + item("item-001").getId(),
                "/campaigns/scope-items/" + item("item-001").getId() + "/decision-form", "/connectors",
                "/connectors/new/type-select", "/connectors/new/sarm-source", "/admin/campaigns",
                "/admin/campaigns/" + campaign.getId() + "/runs", "/admin/runs/" + run.getId() + "/report",
                "/admin/audit", "/admin/users", "/admin/users/new")) {
            int status = mvc.perform(get(page).with(admin)).andReturn().getResponse().getStatus();
            assertThat(status).as(page).isEqualTo(200);
        }
    }

    // ---------- helpers ----------

    private void activateNewRun() {
        CampaignRunCreateRequest config = new CampaignRunCreateRequest();
        config.setInterceptBehavior(InterceptBehavior.REQUIRE_COMPLETION);
        run = campaignService.activateRun(campaignService.startCampaignRun(campaign.getId(), config).getId());
    }

    private RequestPostProcessor asCertifier() {
        return user(certifier).roles("CERTIFIER");
    }

    private ScopeItem item(String sourceId) {
        return scopeItems.findLiveBySourceId(campaign.getId(), sourceId).orElseThrow();
    }

    private List<String> dispatchStatuses() {
        return dispatches.findByCampaignId(campaign.getId(), Pageable.unpaged()).map(d -> d.getStatus()).getContent();
    }

    private org.springframework.test.web.servlet.ResultActions decide(String sourceId, String value) throws Exception {
        return mvc.perform(post("/attest/" + item(sourceId).getId() + "/decide")
                .with(asCertifier()).with(csrf()).param("decision", value));
    }

    private org.springframework.test.web.servlet.ResultActions intercept(String subject) throws Exception {
        return mvc.perform(get("/sarm/v1/Intercept/check").param("subject", subject)
                .header("Authorization", "Bearer idp-token")).andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions sendEvent(String body, String token) throws Exception {
        return mvc.perform(post("/sarm/v1/events").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void sourceLists(String... ids) {
        listResponse(java.util.Arrays.stream(ids).map(id -> scopeItemJson(id, true)).toArray(String[]::new));
    }

    private void listResponse(String... items) {
        SOURCE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathEqualTo("/sarm/v1/ScopeItems")).willReturn(okJson(
                "{\"schemas\":[\"urn:ietf:params:sarm:api:messages:1.0:ListResponse\"],\"totalResults\":" + items.length
                        + ",\"startIndex\":1,\"Resources\":[" + String.join(",", items) + "]}")));
    }

    private String scopeItemJson(String id, boolean withOptions) {
        String options = withOptions ? """
                [{"value":"keep_membership","label":"Approve membership"},
                 {"value":"remove_membership","label":"Revoke membership"}]""" : "[]";
        return """
                {"schemas":["urn:ietf:params:sarm:schemas:core:1.0:ScopeItem"],"id":"%s","subjectId":"user:jdoe",
                 "subjectLabel":"Jane Doe","certifierHint":"%s","resourceId":"group:finance",
                 "resourceLabel":"Finance Readers","contextData":{"memberSince":"2023-04-12"},
                 "decisionOptions":%s}""".formatted(id, certifierId, options);
    }

    private static void sourceAnswersDecisions(int status, String value) {
        SOURCE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/sarm/v1/Decisions").willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/scim+json")
                .withBody("{\"schemas\":[\"urn:ietf:params:sarm:schemas:core:1.0:Decision\"],\"decision\":\"" + value + "\"}")));
    }

    private String readId(String body) {
        try {
            return json.readTree(body).path("id").asText();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
