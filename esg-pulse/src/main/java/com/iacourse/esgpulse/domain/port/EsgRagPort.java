package com.iacourse.esgpulse.domain.port;

import com.iacourse.esgpulse.domain.model.EsgRagResponse;

public interface EsgRagPort {

    EsgRagResponse query(String question, String companyId, String pillar);
}
