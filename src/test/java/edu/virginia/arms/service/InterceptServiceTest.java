package edu.virginia.arms.service;

import edu.virginia.arms.dto.response.SarmInterceptResponse;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterceptServiceTest {

    @Mock ScopeItemRepository scopeItemRepository;
    @Mock CampaignRunRepository campaignRunRepository;
    @Mock CertifierIdentityService certifierIdentity;
    @Mock CacheService cacheService;
    @InjectMocks InterceptService service;

    @BeforeEach
    void setUp() {
        when(certifierIdentity.identifierFor("dhutchins")).thenReturn("user:dhutchins");
    }

    @Test
    void looksUpTheUserAsCertifierNotAsSubject() {
        pending(campaign(InterceptBehavior.ADVISORY));

        SarmInterceptResponse verdict = check(null);
        assertThat(verdict.getAction()).isEqualTo("redirect_optional");
        verify(scopeItemRepository).findPendingForCertifier("user:dhutchins");
    }

    @Test
    void takesTheMostRestrictiveRunAndSendsTheUserThere() {
        Campaign optional = campaign(InterceptBehavior.ALLOW_DEFERRAL);
        Campaign required = campaign(InterceptBehavior.REQUIRE_COMPLETION);
        pending(optional, required);

        SarmInterceptResponse verdict = check(null);
        assertThat(verdict.getAction()).isEqualTo("redirect_required");
        assertThat(verdict.getRedirectUrl()).isEqualTo("https://arms.test/attest/intercept/" + required.getId());
        verify(cacheService, never()).put(anyString(), any(), anyInt());
    }

    @Test
    void doesNotNameTheCampaignToTheIdp() {
        pending(campaign(InterceptBehavior.ADVISORY));
        assertThat(check(null).getMessage()).doesNotContain("Secret campaign");
    }

    @Test
    void honorsCampaignAudiences() {
        Campaign campaign = campaign(InterceptBehavior.REQUIRE_COMPLETION);
        campaign.setContextData(Map.of("audiences", List.of("https://finance.test")));
        pending(campaign);

        assertThat(check("https://other.test").getAction()).isEqualTo("none");
        assertThat(check("https://finance.test").getAction()).isEqualTo("redirect_required");
    }

    @Test
    void failsOpen() {
        when(scopeItemRepository.findPendingForCertifier(anyString())).thenThrow(new IllegalStateException("db down"));
        assertThat(check(null).getAction()).isEqualTo("none");
    }

    private SarmInterceptResponse check(String audience) {
        return service.checkInterceptVerdict("dhutchins", audience, "https://arms.test/");
    }

    private Campaign campaign(InterceptBehavior behavior) {
        Campaign campaign = Campaign.builder().name("Secret campaign").build();
        campaign.setId(UUID.randomUUID());
        CampaignRun run = CampaignRun.builder().campaign(campaign).state("active").interceptBehavior(behavior).build();
        when(campaignRunRepository.findFirstByCampaignIdAndStateAndDeletedAtIsNullOrderByStartedAtDesc(campaign.getId(), "active"))
                .thenReturn(Optional.of(run));
        return campaign;
    }

    private void pending(Campaign... campaigns) {
        when(scopeItemRepository.findPendingForCertifier("user:dhutchins")).thenReturn(
                java.util.Arrays.stream(campaigns).map(c -> ScopeItem.builder().campaign(c).build()).toList());
    }
}
