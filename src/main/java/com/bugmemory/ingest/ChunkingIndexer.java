package com.bugmemory.ingest;

import com.bugmemory.ingest.IngestionRepository.BugChunkTarget;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.EmbeddingProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Splits each redacted bug record and its linked fix diff into bounded chunks,
 * computes vector embeddings when enabled, and persists chunks for hybrid retrieval.
 */
@Service
public class ChunkingIndexer {

    private static final int MAX_CHUNK_CHARS = 1500;

    private final IngestionRepository ingestionRepository;
    private final RedactionService redactionService;
    private final Optional<EmbeddingProvider> embeddingProvider;

    @Autowired
    public ChunkingIndexer(
            IngestionRepository ingestionRepository,
            RedactionService redactionService,
            ObjectProvider<EmbeddingProvider> embeddingProvider
    ) {
        this(ingestionRepository, redactionService, Optional.ofNullable(embeddingProvider.getIfAvailable()));
    }

    ChunkingIndexer(
            IngestionRepository ingestionRepository,
            RedactionService redactionService,
            Optional<EmbeddingProvider> embeddingProvider
    ) {
        this.ingestionRepository = ingestionRepository;
        this.redactionService = redactionService;
        this.embeddingProvider = embeddingProvider;
    }

    public int indexRepositoryChunks(long tenantId, long repoId) {
        List<BugChunkTarget> targets = ingestionRepository.findFixTargetsForChunking(tenantId, repoId);
        int chunksWritten = 0;
        for (BugChunkTarget target : targets) {
            chunksWritten += indexTarget(tenantId, repoId, target);
        }
        return chunksWritten;
    }

    public int indexTarget(long tenantId, long repoId, BugChunkTarget target) {
        List<ChunkDraft> drafts = buildChunks(target);
        int count = 0;
        for (int i = 0; i < drafts.size(); i++) {
            ChunkDraft draft = drafts.get(i);
            String redacted = redactionService.redact(draft.content());
            float[] vector = embeddingProvider
                    .flatMap(provider -> provider.embed(redacted))
                    .orElse(null);

            ingestionRepository.upsertChunk(
                    tenantId,
                    repoId,
                    target.bugRecordId(),
                    target.fixId(),
                    i,
                    draft.chunkType(),
                    redacted,
                    vector
            );
            count++;
        }
        return count;
    }

    private record ChunkDraft(String chunkType, String content) {
    }

    private static List<ChunkDraft> buildChunks(BugChunkTarget target) {
        List<ChunkDraft> drafts = new ArrayList<>();

        StringBuilder summary = new StringBuilder();
        if (hasText(target.issueTitleRedacted())) {
            summary.append(target.issueTitleRedacted()).append('\n');
        }
        if (hasText(target.issueBodyRedacted())) {
            summary.append(target.issueBodyRedacted()).append('\n');
        }
        if (hasText(target.commitMessageRedacted())) {
            summary.append("Fix commit: ").append(target.commitMessageRedacted());
        }
        for (String slice : splitBounded(summary.toString().trim(), MAX_CHUNK_CHARS)) {
            drafts.add(new ChunkDraft("BUG_REPORT", slice));
        }

        if (hasText(target.diffRedacted())) {
            for (String slice : splitBounded(target.diffRedacted(), MAX_CHUNK_CHARS)) {
                drafts.add(new ChunkDraft("FIX_DIFF", slice));
            }
        }
        return drafts;
    }

    static List<String> splitBounded(String text, int maxChars) {
        if (!hasText(text)) {
            return List.of();
        }
        List<String> slices = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + maxChars);
            if (end < text.length()) {
                int newline = text.lastIndexOf('\n', end);
                if (newline > start + (maxChars / 2)) {
                    end = newline + 1;
                }
            }
            String piece = text.substring(start, end).trim();
            if (!piece.isEmpty()) {
                slices.add(piece);
            }
            start = end;
        }
        return slices;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
