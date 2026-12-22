package edu.virginia.arms.service;

import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.repository.DecisionRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Service for managing ScopeItems.
 */
@Service
@RequiredArgsConstructor
public class ScopeItemService {

    private final ScopeItemRepository scopeItemRepository;
    private final DecisionRepository decisionRepository;

    @Transactional(readOnly = true)
    public ScopeItem getScopeItem(UUID id) {
        return scopeItemRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("ScopeItem", id.toString()));
    }

    @Transactional(readOnly = true)
    public Page<ScopeItem> listScopeItems(UUID campaignId, String subjectType, String status, Pageable pageable) {
        // Scope items belong to the campaign, not the run. Every item has the same internal
        // subjectType, so that filter is accepted for compatibility but has no effect.
        return status == null
                ? scopeItemRepository.findByCampaignId(campaignId, pageable)
                : scopeItemRepository.findByCampaignIdAndStatus(campaignId, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<Decision> getDecisionsForScopeItem(UUID scopeItemId, Pageable pageable) {
        List<Decision> decisions = decisionRepository.findByScopeItemId(scopeItemId);
        int start = Math.min((int) pageable.getOffset(), decisions.size());
        int end = Math.min((start + pageable.getPageSize()), decisions.size());
        return new PageImpl<>(decisions.subList(start, end), pageable, decisions.size());
    }

    @Transactional(readOnly = true)
    public Page<Decision> getDecisionsForRun(UUID runId, Pageable pageable) {
        return decisionRepository.findByCampaignRunIdOrderByDecidedAtDesc(runId, pageable);
    }
}
