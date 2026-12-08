package com.iacourse.esgpulse.domain.port;

import com.iacourse.esgpulse.domain.model.InvestigationReport;

public interface EsgInvestigationPort {

    default InvestigationReport investigate(String question) {
        return investigate(question, false);
    }

    InvestigationReport investigate(String question, boolean readOnly);
}
