package com.umtdg.pfo.portfolio.dto;

import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.umtdg.pfo.portfolio.fund.dto.PortfolioFundUpdate;

import jakarta.validation.Valid;

public record PortfolioUpdate(
    @Valid @JsonProperty("add_codes") Set<PortfolioFundUpdate> updateInfos,
    @JsonProperty("remove_codes") List<String> removeCodes
) {
}
