package com.iacourse.esgpulse.domain.port;

import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;

public interface EsgAnalyzerPort {

    EsgAnalysisResult analyze(EsgVariationInput input);
}
