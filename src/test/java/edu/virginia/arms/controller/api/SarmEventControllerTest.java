package edu.virginia.arms.controller.api;

import edu.virginia.arms.dto.request.SarmEvent;
import edu.virginia.arms.security.SarmPeer;
import edu.virginia.arms.service.SarmEventService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SarmEventControllerTest {

    private final SarmEventService service = mock(SarmEventService.class);
    private final SarmEventController controller = new SarmEventController(service);
    private final SarmPeer peer = new SarmPeer(UUID.randomUUID(), "source");
    private final SarmEvent event = SarmEvent.builder().id("evt-1").type("remediation.confirmed").build();

    @Test
    void aConstraintViolationIsADuplicateOnlyWhenTheEventIsRecorded() {
        when(service.receive(event, peer)).thenThrow(new DataIntegrityViolationException("duplicate key"));
        when(service.isRecorded(event, peer)).thenReturn(true);

        ResponseEntity<?> response = controller.receive(event, peer);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(((Map<?, ?>) response.getBody()).get("status")).isEqualTo("duplicate");
    }

    @Test
    void anyOtherConstraintViolationAsksTheSenderToRedeliver() {
        when(service.receive(event, peer)).thenThrow(new DataIntegrityViolationException("value too long"));
        when(service.isRecorded(event, peer)).thenReturn(false);

        ResponseEntity<?> response = controller.receive(event, peer);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
    }

    @Test
    void refusesAnEnvelopeFieldTooLongToStore() {
        SarmEvent tooLong = SarmEvent.builder().id("evt-2").source("s".repeat(501)).build();

        ResponseEntity<?> response = controller.receive(tooLong, peer);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
    }
}
