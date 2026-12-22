package edu.virginia.arms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import edu.virginia.arms.dto.request.CampaignCreateRequest;
import edu.virginia.arms.dto.request.CampaignRunCreateRequest;
import edu.virginia.arms.dto.request.EmailConnectorCreateRequest;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.GreenMailUtil;
import com.icegreen.greenmail.util.ServerSetupTest;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.extension.RegisterExtension;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.CommunicationLogRepository;
import edu.virginia.arms.repository.UserRepository;
import edu.virginia.arms.service.RunLifecycleService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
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
@SpringBootTest(properties = {"arms.base-url=https://arms.test", "arms.intercept.token=idp-token",
        "arms.scheduler.enabled=false", "arms.scheduler.zone=UTC"}) // the tests make the passes themselves
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers
class SarmRoundTripIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static final WireMockServer SOURCE = new WireMockServer(options().dynamicPort());

    @RegisterExtension
    static final GreenMailExtension MAIL = new GreenMailExtension(ServerSetupTest.SMTP.dynamicPort())
            .withPerMethodLifecycle(false);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ConnectorService connectorService;
    @Autowired CampaignService campaignService;
    @Autowired UserService userService;
    @Autowired ScopeItemRepository scopeItems;
    @Autowired DecisionRepository decisions;
    @Autowired RemediationDispatchRepository dispatches;
    @Autowired RunLifecycleService lifecycle;
    @Autowired CampaignRepository campaigns;
    @Autowired CampaignRunRepository runs;
    @Autowired UserRepository users;
    @Autowired CommunicationLogRepository communications;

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

    @Test
    void theSchedulerRunsACampaignFromItsStartDateToItsEndDate() throws Exception {
        MAIL.purgeEmailFromAllMailboxes();
        campaignService.closeRun(run.getId());
        String certifierMail = certifier + "@example.edu";
        users.findById(certifierUserId).ifPresent(u -> { u.setEmail(certifierMail); users.save(u); });
        String managerMail = "manager-" + certifier + "@example.edu";
        userService.createUser("mgr-" + certifier, "Morgan", managerMail, null, "password", Set.of(UserRole.CAMPAIGN_MANAGER));

        EmailConnectorCreateRequest smtp = new EmailConnectorCreateRequest();
        smtp.setName("Mail " + certifier);
        smtp.setSmtpHost("127.0.0.1");
        smtp.setSmtpPort(MAIL.getSmtp().getPort());
        smtp.setSmtpTls(false);
        smtp.setFromAddress("arms@example.edu");
        smtp.setFromName("Access Reviews");
        smtp.setStatus("ACTIVE");
        Campaign stored = campaigns.findById(campaign.getId()).orElseThrow();
        stored.setEmailConnector(connectorService.registerEmailConnector(smtp));
        campaigns.save(stored);

        LocalDate start = LocalDate.of(2027, 3, 1);
        CampaignRunCreateRequest config = new CampaignRunCreateRequest();
        config.setInterceptBehavior(InterceptBehavior.REQUIRE_COMPLETION);
        config.setStartDate(start);
        config.setEndDate(start.plusDays(7));
        config.setReminderIntervalDays(2);
        config.setMaxReminders(1);
        config.setDefaultDecisionValue("remove_membership");
        UUID scheduled = campaignService.startCampaignRun(campaign.getId(), config).getId();
        int scopeReads = SOURCE.findAll(getRequestedFor(urlPathEqualTo("/sarm/v1/ScopeItems"))).size();

        // The day before: nothing happens.
        lifecycle.runOnce(on(start.minusDays(1)));
        assertThat(runs.findById(scheduled).orElseThrow().getState()).isEqualTo("pending");

        // The start date: scope is read again, the run opens, the certifier is told once.
        lifecycle.runOnce(on(start));
        lifecycle.runOnce(on(start));
        assertThat(runs.findById(scheduled).orElseThrow().getState()).isEqualTo("active");
        assertThat(SOURCE.findAll(getRequestedFor(urlPathEqualTo("/sarm/v1/ScopeItems"))).size()).isGreaterThan(scopeReads);
        assertThat(mailTo(certifierMail)).hasSize(1);
        MimeMessage launch = mailTo(certifierMail).get(0);
        assertThat(launch.getSubject()).startsWith("Access reviews waiting for you");
        assertThat(launch.getFrom()[0].toString()).contains("arms@example.edu");
        assertThat(GreenMailUtil.getBody(launch)).contains("2 access reviews").contains("https://arms.test/attest");

        // The certifier decides one. Two days on, the single reminder covers what is left.
        run = runs.findById(scheduled).orElseThrow();
        decide("item-001", "keep_membership");
        lifecycle.runOnce(on(start.plusDays(1)));
        assertThat(mailTo(certifierMail)).hasSize(1);
        lifecycle.runOnce(on(start.plusDays(2)));
        lifecycle.runOnce(on(start.plusDays(5)));
        assertThat(mailTo(certifierMail)).hasSize(2);
        MimeMessage reminder = mailTo(certifierMail).get(1);
        assertThat(reminder.getSubject()).startsWith("Final reminder");
        assertThat(GreenMailUtil.getBody(reminder)).contains("1 access review ");

        // The end date itself is still inside the run.
        lifecycle.runOnce(on(start.plusDays(7)));
        assertThat(runs.findById(scheduled).orElseThrow().getState()).isEqualTo("active");

        // The day after: the default goes to the source as ARMS's decision, then the run closes.
        sourceAnswersDecisions(201, "remove_membership");
        lifecycle.runOnce(on(start.plusDays(8)));
        CampaignRun closed = runs.findById(scheduled).orElseThrow();
        assertThat(closed.getState()).isEqualTo("closed");
        assertThat(closed.getDecidedItems()).isEqualTo(2);
        List<LoggedRequest> sent = SOURCE.findAll(postRequestedFor(urlEqualTo("/sarm/v1/Decisions")));
        JsonNode wire = json.readTree(sent.get(sent.size() - 1).getBodyAsString());
        assertThat(wire.path("decision").asText()).isEqualTo("remove_membership");
        assertThat(wire.path("scopeItemId").asText()).isEqualTo("item-002");
        assertThat(wire.path("certifierId").asText()).isEqualTo("arms-system");
        assertThat(decisions.findByScopeItemId(item("item-002").getId()).get(0).getChannel()).isEqualTo("default_action");
        assertThat(mailTo(managerMail)).hasSize(1);
        assertThat(GreenMailUtil.getBody(mailTo(managerMail).get(0)))
                .contains("Decided by certifiers: 1").contains("Decided by the default at close: 1");

        // Every message is on the record, and the pages that show it render.
        assertThat(communications.findByCampaignRunId(scheduled))
                .extracting(c -> c.getTemplateName() + ":" + c.getStatus())
                .contains("launch:sent", "reminder:sent", "closed:sent");
        RequestPostProcessor admin = user("admin").roles("ADMIN", "CAMPAIGN_MANAGER");
        for (String page : List.of("/campaigns/" + campaign.getId() + "/runs/" + scheduled, "/admin/runs/" + scheduled + "/report")) {
            mvc.perform(get(page).with(admin)).andExpect(status().isOk())
                    .andExpect(content().string(containsString(certifierMail)))
                    .andExpect(content().string(containsString("Final reminder")));
        }
    }

    @Test
    void mailThatCannotBeSentIsRecordedRetriedLaterAndDoesNotStopTheRun() {
        EmailConnectorCreateRequest smtp = new EmailConnectorCreateRequest();
        smtp.setName("Dead mail " + certifier);
        smtp.setSmtpHost("127.0.0.1");
        smtp.setSmtpPort(1); // nothing listens here
        smtp.setSmtpTls(false);
        smtp.setFromAddress("arms@example.edu");
        smtp.setStatus("ACTIVE");
        Campaign stored = campaigns.findById(campaign.getId()).orElseThrow();
        stored.setEmailConnector(connectorService.registerEmailConnector(smtp));
        campaigns.save(stored);
        users.findById(certifierUserId).ifPresent(u -> { u.setEmail(certifier + "@example.edu"); users.save(u); });

        lifecycle.runOnce(Clock.systemUTC());
        lifecycle.runOnce(Clock.systemUTC());

        assertThat(communications.findByCampaignRunId(run.getId()))
                .extracting(c -> c.getTemplateName() + ":" + c.getStatus()).containsExactly("launch:failed");
        CampaignRun after = runs.findById(run.getId()).orElseThrow();
        assertThat(after.getState()).isEqualTo("active");
        assertThat(after.getLaunchNotifiedAt()).as("still owed").isNull();

        // An hour later it is tried again.
        lifecycle.runOnce(Clock.offset(Clock.systemUTC(), java.time.Duration.ofMinutes(61)));
        assertThat(communications.findByCampaignRunId(run.getId())).hasSize(2);
    }

    @Test
    void theLoginAndConnectorFormsRenderWithoutAnyProvider() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"password\"")));
        RequestPostProcessor admin = user("admin").roles("ADMIN");
        for (String page : List.of("/connectors/new/auth-source", "/connectors/new/email")) {
            assertThat(mvc.perform(get(page).with(admin)).andReturn().getResponse().getStatus()).as(page).isEqualTo(200);
        }
        // A provider that is not registered has no sign-in address.
        mvc.perform(get("/oauth2/authorization/" + UUID.randomUUID())).andExpect(status().is4xxClientError());
        mvc.perform(get("/saml2/authenticate/" + UUID.randomUUID())).andExpect(status().is4xxClientError());
    }

    // ---------- helpers ----------

    private static Clock on(LocalDate day) {
        return Clock.fixed(day.atTime(9, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    }

    private static List<MimeMessage> mailTo(String address) throws Exception {
        List<MimeMessage> found = new java.util.ArrayList<>();
        for (MimeMessage message : MAIL.getReceivedMessages()) {
            if (message.getAllRecipients()[0].toString().contains(address)) found.add(message);
        }
        return found;
    }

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
