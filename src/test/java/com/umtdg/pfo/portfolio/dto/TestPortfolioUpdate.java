package com.umtdg.pfo.portfolio.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import org.springframework.boot.test.json.JacksonTester;

import com.umtdg.pfo.portfolio.fund.dto.PortfolioFundUpdate;

@JsonTest
class TestPortfolioUpdate {
    @Autowired
    JacksonTester<PortfolioUpdate> json;

    @Test
    void givenClientJson_shouldDecodePortfolioUpdate() throws Exception {
        String clientJson = """
            {
                "add_codes": [
                    {
                        "fund_code": "AAA",
                        "weight": null,
                        "min_amount": null,
                        "owned_amount": 12,
                        "total_money_spent": 3400.5
                    }
                ],
                "remove_codes": ["BBB"]
            }
            """;

        PortfolioUpdate update = json.parseObject(clientJson);

        assertEquals(1, update.updateInfos().size());
        PortfolioFundUpdate fundUpdate = update.updateInfos().iterator().next();
        assertEquals("AAA", fundUpdate.getFundCode());
        assertEquals(null, fundUpdate.getWeight());
        assertEquals(12, fundUpdate.getOwnedAmount());
        assertEquals(3400.5, fundUpdate.getMoneySpent());

        assertEquals(List.of("BBB"), update.removeCodes());
    }
}
