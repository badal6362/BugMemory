package com.bugmemory.ingest;

import com.bugmemory.ingest.GitHubModels.IngestionJobSummary;
import com.bugmemory.ingest.IngestionRepository.RepoState;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import com.bugmemory.security.TokenCryptoService;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Dispatches repository ingestion as an asynchronous background job so
 * search requests remain synchronous and non-blocking.
 */
@Service
public class BackgroundIngestionCoordinator {

    private final IngestionRepository ingestionRepository;
    private final IngestionService ingestionService;
    private final TokenCryptoService tokenCryptoService;

    public BackgroundIngestionCoordinator(
            IngestionRepository ingestionRepository,
            IngestionService ingestionService,
            TokenCryptoService tokenCryptoService
    ) {
        this.ingestionRepository = ingestionRepository;
        this.ingestionService = ingestionService;
        this.tokenCryptoService = tokenCryptoService;
    }

    public IngestionJobSummary submitBackgroundJob(
            TenantPrincipal principal,
            String owner,
            String repoName,
            String optionalReadOnlyToken
    ) {
        IngestionService.validateSlug(owner, repoName);
        String encryptedToken = (optionalReadOnlyToken != null && !optionalReadOnlyToken.isBlank())
                ? tokenCryptoService.encrypt(optionalReadOnlyToken)
                : null;
        String keyVersion = encryptedToken == null ? null : "v1";

        RepoState repo = ingestionRepository.upsertRepo(
                principal.tenantId(), owner, repoName, encryptedToken, keyVersion);
        long jobId = ingestionRepository.createJob(principal.tenantId(), repo.id(), "QUEUED");

        runJobAsync(principal, owner, repoName, repo, jobId);
        return new IngestionJobSummary(
                jobId, principal.tenantId(), repo.id(), repo.fullName(), "QUEUED", 0, "");
    }

    @Async
    public void runJobAsync(
            TenantPrincipal principal,
            String owner,
            String repoName,
            RepoState repo,
            long jobId
    ) {
        TenantContext.runAs(principal, () ->
                ingestionService.executeIngestionJob(
                        principal.tenantId(), principal.username(), owner, repoName, repo, jobId));
    }
}
