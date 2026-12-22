package edu.virginia.arms.service;

import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.exception.ConflictException;
import edu.virginia.arms.exception.DecisionNotificationException;
import edu.virginia.arms.exception.InvalidDecisionException;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.DecisionRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.security.DecisionActor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DecisionServiceTest {

    private static final DecisionActor CERTIFIER = new DecisionActor("dhutchins", false);

    @Mock ScopeItemRepository scopeItemRepository;
    @Mock DecisionRepository decisionRepository;
    @Mock CampaignRunRepository campaignRunRepository;
    @Mock CertifierIdentityService certifierIdentity;
    @Mock AuditService auditService;
    @Mock ConnectorService connectorService;
    @InjectMocks DecisionService service;

    private final UUID itemId = UUID.randomUUID();
    private ScopeItem item;

    @BeforeEach
    void setUp() {
        Campaign campaign = Campaign.builder().name("Annual review").build();
        campaign.setId(UUID.randomUUID());
        CampaignRun run = CampaignRun.builder().campaign(campaign).state("active").build();
        run.setId(UUID.randomUUID());
        item = ScopeItem.builder().campaign(campaign).sourceId("item-001").subjectLabel("Jane Doe")
                .assignedCertifierId("user:dhutchins").decisionOptions(List.of("keep", "remove")).build();
        item.setId(itemId);

        when(scopeItemRepository.findByIdAndDeletedAtIsNull(itemId)).thenReturn(Optional.of(item));
        when(certifierIdentity.identifierFor(anyString())).thenAnswer(i -> "user:" + i.getArgument(0));
        when(decisionRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(decisionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(campaignRunRepository.findFirstByCampaignIdAndStateAndDeletedAtIsNullOrderByStartedAtDesc(any(), eq("active")))
                .thenReturn(Optional.of(run));
    }

    @Test
    void recordsUnderTheCertifiersSourceIdentifierAndWithoutAComment() {
        Decision decision = service.recordDecision(itemId, request("keep"), CERTIFIER);

        assertThat(decision.getCertifierId()).isEqualTo("user:dhutchins");
        assertThat(decision.getDelegatedFrom()).isNull();
        assertThat(decision.getCampaignRunId()).isNotNull();
        assertThat(item.isDecided()).isTrue();
    }

    @Test
    void rejectsSomeoneElsesItem() {
        assertThatThrownBy(() -> service.recordDecision(itemId, request("keep"), new DecisionActor("kmurphy", false)))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(connectorService);
    }

    @Test
    void anAdministratorDecidesInTheirOwnNameOnTheCertifiersBehalf() {
        Decision decision = service.recordDecision(itemId, request("keep"), new DecisionActor("admin", true));

        assertThat(decision.getCertifierId()).isEqualTo("user:admin");
        assertThat(decision.getDelegatedFrom()).isEqualTo("user:dhutchins");
    }

    @Test
    void neverSendsAnUndeclaredValue() {
        assertThatThrownBy(() -> service.recordDecision(itemId, request("approve"), CERTIFIER))
                .isInstanceOf(InvalidDecisionException.class);
        verifyNoInteractions(connectorService);
    }

    @Test
    void requiresAnActiveRun() {
        when(campaignRunRepository.findFirstByCampaignIdAndStateAndDeletedAtIsNullOrderByStartedAtDesc(any(), any()))
                .thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.recordDecision(itemId, request("keep"), CERTIFIER))
                .isInstanceOf(ConflictException.class);
        verifyNoInteractions(connectorService);
    }

    @Test
    void storesNothingWhenTheSourceDoesNotConfirm() {
        doThrow(new DecisionNotificationException("down", 0)).when(connectorService).dispatchDecision(any(), any());

        assertThatThrownBy(() -> service.recordDecision(itemId, request("keep"), CERTIFIER))
                .isInstanceOf(DecisionNotificationException.class);
        verify(decisionRepository, never()).save(any());
        assertThat(item.isPending()).isTrue();
    }

    @Test
    void aRetryReusesTheDecisionIdButTheNextCycleGetsANewOne() {
        String first = service.recordDecision(itemId, request("keep"), CERTIFIER).getIdempotencyKey();

        reopen();
        String retry = service.recordDecision(itemId, request("keep"), CERTIFIER).getIdempotencyKey();
        assertThat(retry).as("nothing was stored, so this is the same attempt").isEqualTo(first);

        reopen();
        when(decisionRepository.countByScopeItemId(itemId)).thenReturn(1L);
        String nextCycle = service.recordDecision(itemId, request("keep"), CERTIFIER).getIdempotencyKey();
        assertThat(nextCycle).as("a recertification is a new decision").isNotEqualTo(first);
    }

    private void reopen() {
        item.setStatus("pending");
        item.setDecision(null);
    }

    private static DecisionRequest request(String value) {
        DecisionRequest request = new DecisionRequest();
        request.setDecision(value);
        return request;
    }
}
