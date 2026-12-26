package com.bugmemory.eval;

import com.bugmemory.eval.EvaluationModels.EvaluationReport;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class EvaluationApiController {

    private final RetrievalEvaluationService evaluationService;

    public EvaluationApiController(RetrievalEvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    @PostMapping("/evaluate")
    public EvaluationReport evaluate(@RequestParam(value = "repository", required = false) String repository) {
        return evaluationService.evaluateDatabaseFixedBugs(repository);
    }
}
