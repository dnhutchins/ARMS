package edu.virginia.arms.service;

import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.exception.ConflictException;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.service.mail.CampaignMailer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** What the scheduler does on one pass, and what it leaves for the next. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RunLifecycleServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 3, 10);

    @Mock CampaignRunRepository runs;
    @Mock ScopeItemRepository items;
    @Mock CampaignService campaignService;
    @Mock ConnectorService connectorService;
    @Mock DecisionService decisionService;
    @Mock CampaignMailer mailer;
    @InjectMocks RunLifecycleService lifecycle;

    private final UUID campaignId = UUID.randomUUID();
    private CampaignRun run;

    @BeforeEach
    void aRun() {
        ReflectionTestUtils.setField(lifecycle, "zone", "UTC");
        ReflectionTestUtils.setField(lifecycle, "closeRetryHours", 24L);
        ReflectionTestUtils.setField(lifecycle, "mailRetryMinutes", 60L);
        Campaign campaign = Campaign.builder().name("Finance access").build();
        campaign.setId(campaignId);
        run = CampaignRun.builder().campaign(campaign).startDate(TODAY.minusDays(14)).endDate(TODAY.minusDays(1))
                .reminderIntervalDays(3).maxReminders(2).remindersSent(0).totalItems(3).decidedItems(1).build();
        run.setId(UUID.randomUUID());
        when(campaignService.closeRun(run.getId())).thenReturn(run);
    }

    @Test
    void aRunDueToOpenIsSyncedThenOpened() {
        run.setEndDate(TODAY.plusDays(30));
        when(runs.findDueToOpen(TODAY)).thenReturn(List.of(run));
        when(campaignService.hasSource(campaignId)).thenReturn(true);

        lifecycle.runOnce(at(TODAY, 9));

        InOrder order = inOrder(connectorService, campaignService);
        order.verify(connectorService).syncCampaign(campaignId);
        order.verify(campaignService).activateRun(run.getId());
    }

    @Test
    void aRunWhoseSourceCannotBeReadStaysPendingAndOthersStillOpen() {
        run.setEndDate(TODAY.plusDays(30));
        CampaignRun other = CampaignRun.builder().campaign(run.getCampaign()).endDate(TODAY.plusDays(5)).build();
        other.setId(UUID.randomUUID());
        Campaign otherCampaign = Campaign.builder().name("Other").build();
        otherCampaign.setId(UUID.randomUUID());
        other.setCampaign(otherCampaign);
        when(runs.findDueToOpen(TODAY)).thenReturn(List.of(run, other));
        when(campaignService.hasSource(campaignId)).thenReturn(true);
        doThrow(new IllegalStateException("source is down")).when(connectorService).syncCampaign(campaignId);

        lifecycle.runOnce(at(TODAY, 9));

        verify(campaignService, never()).activateRun(run.getId());
        verify(campaignService).activateRun(other.getId());
    }

    @Test
    void aRunWhoseWholeWindowHasPassedIsNotOpened() {
        when(runs.findDueToOpen(TODAY)).thenReturn(List.of(run)); // ended yesterday
        lifecycle.runOnce(at(TODAY, 9));
        verify(campaignService, never()).activateRun(any());
    }

    @Test
    void theLaunchNoticeGoesOnceThenRemindersAtTheIntervalUpToTheMaximum() {
        when(runs.findAllActive()).thenReturn(List.of(run));

        lifecycle.runOnce(at(TODAY, 9));
        verify(mailer).sendLaunch(eq(run.getId()), any());

        run.setLaunchNotifiedAt(at(TODAY, 9).instant());
        lifecycle.runOnce(at(TODAY.plusDays(2), 9));
        verify(mailer, never()).sendReminder(any(), any());

        lifecycle.runOnce(at(TODAY.plusDays(3), 9));
        verify(mailer, times(1)).sendReminder(eq(run.getId()), any());

        run.setRemindersSent(1);
        run.setLastReminderAt(at(TODAY.plusDays(3), 9).instant());
        lifecycle.runOnce(at(TODAY.plusDays(5), 9));
        verify(mailer, times(1)).sendReminder(eq(run.getId()), any());
        lifecycle.runOnce(at(TODAY.plusDays(6), 9));
        verify(mailer, times(2)).sendReminder(eq(run.getId()), any());

        run.setRemindersSent(2);
        run.setLastReminderAt(at(TODAY.plusDays(6), 9).instant());
        lifecycle.runOnce(at(TODAY.plusDays(60), 9));
        verify(mailer, times(2)).sendReminder(eq(run.getId()), any());
        verify(mailer, times(1)).sendLaunch(eq(run.getId()), any());
    }

    @Test
    void atCloseTheDefaultIsRecordedOnlyWhereTheSourceOffersIt() {
        run.setDefaultDecisionValue("remove_membership");
        ScopeItem offers = item("keep_membership", "remove_membership");
        ScopeItem doesNot = item("keep_membership");
        when(runs.findDueToClose(TODAY)).thenReturn(List.of(run));
        when(items.findByCampaignIdAndStatus(campaignId, "pending")).thenReturn(List.of(offers, doesNot));
        when(items.countPendingByCampaignId(campaignId)).thenReturn(1L);
        run.setDecidedItems(2);

        lifecycle.runOnce(at(TODAY, 0));

        verify(decisionService).recordDecision(eq(offers.getId()),
                argThat(r -> "remove_membership".equals(r.getDecision()) && "default_action".equals(r.getChannel())),
                argThat(actor -> RunLifecycleService.SYSTEM_ACTOR.equals(actor.username())));
        verify(decisionService, never()).recordDecision(eq(doesNot.getId()), any(), any());
        verify(campaignService).closeRun(run.getId());
        ArgumentCaptor<CampaignMailer.CloseSummary> summary = ArgumentCaptor.forClass(CampaignMailer.CloseSummary.class);
        verify(mailer).sendClosed(eq(run.getId()), summary.capture());
        assertThat(summary.getValue()).isEqualTo(new CampaignMailer.CloseSummary(3, 1, 1, 1, 0));
    }

    @Test
    void withoutADefaultTheRunJustCloses() {
        when(runs.findDueToClose(TODAY)).thenReturn(List.of(run));
        when(items.findByCampaignIdAndStatus(campaignId, "pending")).thenReturn(List.of(item("keep_membership")));

        lifecycle.runOnce(at(TODAY, 0));

        verify(decisionService, never()).recordDecision(any(), any(), any());
        verify(campaignService).closeRun(run.getId());
    }

    @Test
    void aRunStaysOpenWhileTheSourceRefusesDefaultsThenClosesAnyway() {
        run.setDefaultDecisionValue("remove_membership");
        ScopeItem item = item("remove_membership");
        when(runs.findDueToClose(any())).thenReturn(List.of(run));
        when(items.findByCampaignIdAndStatus(campaignId, "pending")).thenReturn(List.of(item));
        when(decisionService.recordDecision(any(), any(), any())).thenThrow(new ConflictException("source is down"));

        lifecycle.runOnce(at(TODAY, 0));       // the end date was yesterday
        lifecycle.runOnce(at(TODAY, 23));
        verify(campaignService, never()).closeRun(any());

        lifecycle.runOnce(at(TODAY.plusDays(1), 0));   // 24 hours after the run ended
        verify(campaignService).closeRun(run.getId());
        verify(mailer).sendClosed(eq(run.getId()), argThat(s -> s.defaultFailed() == 1 && s.defaulted() == 0));
    }

    private ScopeItem item(String... options) {
        ScopeItem item = ScopeItem.builder().decisionOptions(List.of(options)).build();
        item.setId(UUID.randomUUID());
        return item;
    }

    private static Clock at(LocalDate day, int hour) {
        return Clock.fixed(day.atTime(hour, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    }
}
