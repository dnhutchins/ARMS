package edu.virginia.arms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import edu.virginia.arms.dto.response.SarmDecision;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.exception.SarmProtocolException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@WireMockTest
class SarmClientTest {

    private static final String TOKEN = "source-token";

    private final ObjectMapper objectMapper = Jackson2ObjectMapperBuilder.json().build();
    private SarmClient client;
    private String baseUrl;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wireMock) {
        client = new SarmClient(new RestTemplateBuilder(), objectMapper);
        baseUrl = wireMock.getHttpBaseUrl();
    }

    // ---------- Scope discovery ----------

    @Test
    void readsEveryPageWhenTheSourceCapsPageSize() {
        page(1, 3, item("a", true), item("b", true));
        page(3, 3, item("c", true));

        assertThat(client.fetchScopeItems(baseUrl, TOKEN)).extracting(SarmScopeItem::getId)
                .containsExactly("a", "b", "c");
    }

    @Test
    void refusesAPartialScope() {
        page(1, 3, item("a", true));
        page(2, 3);

        assertThatThrownBy(() -> client.fetchScopeItems(baseUrl, TOKEN))
                .isInstanceOf(SarmProtocolException.class).hasMessageContaining("partial scope");
    }

    @Test
    void doesNotMistakeANonSarmBodyForAnEmptyScope() {
        stubFor(get(urlPathEqualTo("/sarm/v1/ScopeItems")).willReturn(okJson("{}")));

        assertThatThrownBy(() -> client.fetchScopeItems(baseUrl, TOKEN))
                .isInstanceOf(SarmProtocolException.class).hasMessageContaining("not a SARM message");
    }

    @Test
    void declinesItemsWithoutDecisionOptions() {
        page(1, 2, item("a", true), item("bad", false));

        assertThat(client.fetchScopeItems(baseUrl, TOKEN)).extracting(SarmScopeItem::getId).containsExactly("a");
    }

    // ---------- Decisions ----------

    @Test
    void aRecognizedDecisionBodyConfirms() {
        decisionsAnswer(201, "{\"schemas\":[\"" + SarmDecision.SCHEMA + "\"],\"scopeItemId\":\"a\",\"decision\":\"keep\"}");

        SarmClient.DecisionAck ack = client.sendDecision(baseUrl, decision(), TOKEN);
        assertThat(ack.completed()).isTrue();
        assertThat(ack.held().getDecision()).isEqualTo("keep");
        verify(postRequestedFor(urlEqualTo("/sarm/v1/Decisions"))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN)));
    }

    @Test
    void aSuccessStatusWithoutASarmBodyDoesNotConfirm() {
        decisionsAnswer(201, "<html>proxy login</html>");

        SarmClient.DecisionAck ack = client.sendDecision(baseUrl, decision(), TOKEN);
        assertThat(ack.completed()).isFalse();
        assertThat(ack.async()).isFalse();
    }

    @Test
    void aSarmConflictIsTerminal() {
        decisionsAnswer(409, "{\"schemas\":[\"" + SarmClient.SCHEMA_ERROR + "\"],\"status\":\"409\",\"detail\":\"no supersession\"}");

        SarmClient.DecisionAck ack = client.sendDecision(baseUrl, decision(), TOKEN);
        assertThat(ack.refused()).isTrue();
        assertThat(ack.detail()).isEqualTo("no supersession");
    }

    @Test
    void anErrorNestedByFastApiIsReadableButNotAuthoritative() {
        decisionsAnswer(409, "{\"detail\":{\"schemas\":[\"" + SarmClient.SCHEMA_ERROR + "\"],\"detail\":\"no supersession\"}}");

        SarmClient.DecisionAck ack = client.sendDecision(baseUrl, decision(), TOKEN);
        assertThat(ack.refused()).isFalse();
        assertThat(ack.detail()).isEqualTo("no supersession");
    }

    // ---------- Capability exchange ----------

    @Test
    void declaresTheReturnChannel() {
        stubFor(post("/sarm/v1/capabilities").willReturn(okJson(
                "{\"schemas\":[\"" + SarmClient.SCHEMA_CAPABILITIES + "\"],\"role\":\"sourceSystem\",\"supportsAsync\":true}")));

        assertThat(client.capabilitiesHandshake(baseUrl, TOKEN, Map.of("url", "https://arms.test/sarm/v1/events"))
                .getSupportsAsync()).isTrue();
        verify(postRequestedFor(urlEqualTo("/sarm/v1/capabilities"))
                .withRequestBody(matchingJsonPath("$.role", equalTo("attestationEngine")))
                .withRequestBody(matchingJsonPath("$.returnChannel.url", equalTo("https://arms.test/sarm/v1/events"))));
    }

    @Test
    void refusesASourceThatRequiresSignatures() {
        stubFor(post("/sarm/v1/capabilities").willReturn(okJson(
                "{\"schemas\":[\"" + SarmClient.SCHEMA_CAPABILITIES + "\"],\"role\":\"sourceSystem\","
                        + "\"signing\":{\"requiresPeerSignatures\":true}}")));

        assertThatThrownBy(() -> client.capabilitiesHandshake(baseUrl, TOKEN, null))
                .isInstanceOf(SarmProtocolException.class).hasMessageContaining("signed Decisions");
    }

    // ---------- helpers ----------

    private static void page(int startIndex, int total, String... items) {
        stubFor(get(urlPathEqualTo("/sarm/v1/ScopeItems"))
                .withQueryParam("startIndex", equalTo(String.valueOf(startIndex)))
                .willReturn(aResponse().withHeader("Content-Type", "application/scim+json").withBody(
                        "{\"schemas\":[\"" + SarmClient.SCHEMA_LIST_RESPONSE + "\"],\"totalResults\":" + total
                                + ",\"startIndex\":" + startIndex + ",\"Resources\":[" + String.join(",", items) + "]}")));
    }

    private static String item(String id, boolean withOptions) {
        String options = withOptions ? "[{\"value\":\"keep\",\"label\":\"Keep\"}]" : "[]";
        return "{\"id\":\"" + id + "\",\"subjectId\":\"s\",\"subjectLabel\":\"S\",\"certifierHint\":\"c\",\"decisionOptions\":" + options + "}";
    }

    private static void decisionsAnswer(int status, String body) {
        stubFor(post("/sarm/v1/Decisions").willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json").withBody(body)));
    }

    private static SarmDecision decision() {
        return SarmDecision.builder().id("d1").scopeItemId("a").decision("keep").certifierId("c")
                .decidedAt("2026-12-21T00:00:00Z").build();
    }
}
