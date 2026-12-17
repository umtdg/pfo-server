package com.umtdg.pfo.portfolio.fund;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.umtdg.pfo.fund.FundService;
import com.umtdg.pfo.portfolio.Portfolio;
import com.umtdg.pfo.portfolio.fund.dto.PortfolioFundPred;
import com.umtdg.pfo.portfolio.price.PortfolioFundPrice;
import com.umtdg.pfo.portfolio.price.PortfolioFundPriceRepository;

class TestPortfolioFundService {
    private static final double DELTA = 1e-9;

    private PortfolioFundPriceRepository fundPriceRepository;
    private PortfolioFundService service;
    private Portfolio portfolio;

    @BeforeEach
    void setUp() {
        fundPriceRepository = mock(PortfolioFundPriceRepository.class);
        service = new PortfolioFundService(
            mock(FundService.class),
            mock(PortfolioFundRepository.class),
            fundPriceRepository
        );

        portfolio = new Portfolio("Portfolio");
        portfolio.setId(UUID.fromString("8a2392ac-7e47-4851-8698-f41a9d51d5e8"));
    }

    PortfolioFundPrice fundPrice(String code, double price, int ownedAmount) {
        PortfolioFundPrice fundPrice = new PortfolioFundPrice();
        fundPrice.setCode(code);
        fundPrice.setTitle(code + " Title");
        fundPrice.setPrice(price);
        fundPrice.setOwnedAmount(ownedAmount);

        return fundPrice;
    }

    List<PortfolioFundPred> getSellPredictions(
        double cash, PortfolioFundPrice... fundPrices
    ) {
        when(fundPriceRepository.findAllLatestByPortfolioId(portfolio.getId(), null))
            .thenReturn(List.of(fundPrices));

        return service.getSellPredictions(portfolio, cash);
    }

    double totalPrice(List<PortfolioFundPred> preds) {
        return preds.stream().mapToDouble(PortfolioFundPred::price).sum();
    }

    @Test
    void givenCash_shouldSplitEquallyAndRoundUp() {
        List<PortfolioFundPred> preds = getSellPredictions(
            1000, fundPrice("AAA", 30, 100), fundPrice("BBB", 70, 100)
        );

        // 500 per fund: ceil(500 / 30) = 17, ceil(500 / 70) = 8
        assertEquals(2, preds.size());
        assertEquals(new PortfolioFundPred("AAA", "AAA Title", 510, 17, 0.51), preds.get(0));
        assertEquals(new PortfolioFundPred("BBB", "BBB Title", 560, 8, 0.56), preds.get(1));
        assertTrue(totalPrice(preds) >= 1000);
    }

    @Test
    void givenExactMultiple_shouldNotOvershoot() {
        List<PortfolioFundPred> preds = getSellPredictions(
            100, fundPrice("AAA", 10, 100), fundPrice("BBB", 25, 100)
        );

        assertEquals(5, preds.get(0).amount());
        assertEquals(2, preds.get(1).amount());
        assertEquals(100, totalPrice(preds), DELTA);
    }

    @Test
    void givenInsufficientOwnedAmount_shouldRedistributeToOtherFunds() {
        List<PortfolioFundPred> preds = getSellPredictions(
            1000, fundPrice("AAA", 10, 20), fundPrice("BBB", 25, 100)
        );

        // AAA can only cover 200 of its 500 share, BBB picks up the other 300
        assertEquals(20, preds.get(0).amount());
        assertEquals(200, preds.get(0).price(), DELTA);
        assertEquals(32, preds.get(1).amount());
        assertEquals(800, preds.get(1).price(), DELTA);
        assertEquals(1000, totalPrice(preds), DELTA);
    }

    @Test
    void givenUnownedFund_shouldExcludeItFromSplit() {
        List<PortfolioFundPred> preds = getSellPredictions(
            100, fundPrice("AAA", 10, 0), fundPrice("BBB", 10, 100)
        );

        assertEquals(new PortfolioFundPred("AAA", "AAA Title", 0, 0, 0), preds.get(0));
        assertEquals(10, preds.get(1).amount());
        assertEquals(100, totalPrice(preds), DELTA);
    }

    @Test
    void givenZeroPrice_shouldExcludeItFromSplit() {
        List<PortfolioFundPred> preds = getSellPredictions(
            100, fundPrice("AAA", 0, 100), fundPrice("BBB", 10, 100)
        );

        assertEquals(0, preds.get(0).amount());
        assertEquals(10, preds.get(1).amount());
    }

    @Test
    void givenCashAboveTotalValue_shouldSellEverything() {
        List<PortfolioFundPred> preds = getSellPredictions(
            1000, fundPrice("AAA", 10, 5), fundPrice("BBB", 20, 3)
        );

        assertEquals(5, preds.get(0).amount());
        assertEquals(3, preds.get(1).amount());
        assertEquals(110, totalPrice(preds), DELTA);
    }

    @Test
    void givenNoFunds_shouldReturnEmptyList() {
        assertTrue(getSellPredictions(1000).isEmpty());
    }
}
