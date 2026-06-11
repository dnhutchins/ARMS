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
    public Page<ScopeItem> listScopeItems(UUID runId, String subjectType, String status, Pageable pageable) {
        Page<ScopeItem> items = scopeItemRepository.findByCampaignRunId(runId, pageable);
        List<ScopeItem> filtered = items.getContent().stream()
                .filter(i -> subjectType == null || subjectType.equals(i.getSubjectType()))
                .filter(i -> status == null || status.equals(i.getStatus()))
                .toList();
        return new PageImpl<>(filtered, pageable, filtered.size());
    }

    @Transactional(readOnly = true)
    public Page<Decision> getDecisionsForScopeItem(UUID scopeItemId, Pageable pageable) {
        List<Decision> decisions = decisionRepository.findByScopeItemId(scopeItemId);
        decisions.sort((a, b) -> b.getDecidedAt().compareTo(a.getDecidedAt()));
        int start = (int) pageable.getOffset();
        int end = Math.min((start + pageable.getPageSize()), decisions.size());
        return new PageImpl<>(decisions.subList(start, end), pageable, decisions.size());
    }

    @Transactional(readOnly = true)
    public Page<Decision> getDecisionsForRun(UUID runId, Pageable pageable) {
        // Get all scope item IDs for this run
        var scopeItems = scopeItemRepository.findByCampaignRunId(runId, Pageable.unpaged());
        var scopeItemIds = scopeItems.getContent().stream()
                .map(ScopeItem::getId)
                .toList();
        // Return decisions for those scope items
        var decisions = scopeItemIds.isEmpty() ? List.<Decision>of()
                : decisionRepository.findAll().stream()
                    .filter(d -> scopeItemIds.contains(d.getScopeItemId()))
                    .toList();
        int start = (int) pageable.getOffset();
        int end = Math.min((start + pageable.getPageSize()), decisions.size());
        return new PageImpl<>(decisions.subList(start, end), pageable, decisions.size());
    }
}
