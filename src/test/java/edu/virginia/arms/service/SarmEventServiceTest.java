package edu.virginia.arms.service;

import edu.virginia.arms.entity.RemediationDispatch;
import edu.virginia.arms.entity.SarmEventLog;
import edu.virginia.arms.repository.RemediationDispatchRepository;
import edu.virginia.arms.repository.SarmEventLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SarmEventServiceTest {

    private static final UUID CONNECTOR = UUID.randomUUID();

    @Mock SarmEventLogRepository eventLogRepository;
    @Mock RemediationDispatchRepository dispatchRepository;
    @InjectMocks SarmEventService service;

    @Test
    void reconcileRetriesEveryUnmatchedEventNotOnlyTheOldest() {
        List<UUID> ids = IntStream.range(0, 250).mapToObj(i -> UUID.randomUUID()).toList();
        when(eventLogRepository.findIdsByOutcomeReceivedAfter(eq(SarmEventService.UNMATCHED), any())).thenReturn(ids);
        List<UUID> retried = new ArrayList<>();
        when(eventLogRepository.findAllById(anyIterable())).thenAnswer(call -> {
            List<SarmEventLog> batch = new ArrayList<>();
            for (Object id : (Iterable<?>) call.getArgument(0)) {
                retried.add((UUID) id);
                batch.add(completion("decision-" + id, "item-1"));
            }
            return batch;
        });

        service.reconcileUnmatched();

        assertThat(retried).containsExactlyElementsOf(ids);
    }

    @Test
    void aCompletionForADispatchFromBeforeV13FallsBackToItsScopeItem() {
        SarmEventLog event = completion("legacy-decision", "item-1");
        when(eventLogRepository.findIdsByOutcomeReceivedAfter(anyString(), any())).thenReturn(List.of(UUID.randomUUID()));
        when(eventLogRepository.findAllById(anyIterable())).thenReturn(List.of(event));
        RemediationDispatch legacy = RemediationDispatch.builder().status("dispatched").build();
        when(dispatchRepository.findOpenByDecision(CONNECTOR, "legacy-decision")).thenReturn(List.of());
        when(dispatchRepository.findOpenLegacyByScopeItem(CONNECTOR, "item-1")).thenReturn(List.of(legacy));

        service.reconcileUnmatched();

        assertThat(legacy.getStatus()).isEqualTo("confirmed");
        assertThat(event.getOutcome()).isEqualTo(SarmEventService.PROCESSED);
        // Never any open dispatch on the item: that could belong to another cycle.
        verify(dispatchRepository, never()).findOpenByScopeItem(any(), anyString());
    }

    @Test
    void aCompletionWithNoMatchStaysUnmatched() {
        SarmEventLog event = completion("not-yet-committed", "item-1");
        when(eventLogRepository.findIdsByOutcomeReceivedAfter(anyString(), any())).thenReturn(List.of(UUID.randomUUID()));
        when(eventLogRepository.findAllById(anyIterable())).thenReturn(List.of(event));

        service.reconcileUnmatched();

        assertThat(event.getOutcome()).isEqualTo(SarmEventService.UNMATCHED);
    }

    private static SarmEventLog completion(String decisionId, String scopeItemId) {
        return SarmEventLog.builder()
                .connectorId(CONNECTOR)
                .eventId("evt-" + decisionId)
                .eventType("remediation.confirmed")
                .outcome(SarmEventService.UNMATCHED)
                .payload(Map.of("data", Map.of("decisionId", decisionId, "scopeItemId", scopeItemId)))
                .build();
    }
}
