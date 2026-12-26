package com.bugmemory.eval;

import com.bugmemory.eval.EvaluationModels.IndexedFixedBug;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.util.List;

public interface EvaluationRepository {

    List<IndexedFixedBug> findEvaluatableFixedBugs(TenantPrincipal principal, String repositoryFullName);
}
