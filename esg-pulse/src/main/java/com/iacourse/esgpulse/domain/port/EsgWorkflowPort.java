package com.iacourse.esgpulse.domain.port;

import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import com.iacourse.esgpulse.domain.model.EsgWorkflowResult;

public interface EsgWorkflowPort {

    EsgWorkflowResult execute(EsgVariationInput input);
}
